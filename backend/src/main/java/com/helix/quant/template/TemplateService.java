package com.helix.quant.template;

import com.helix.quant.strategy.CreateStrategyRequest;
import com.helix.quant.strategy.StrategyCreated;
import com.helix.quant.strategy.StrategyService;
import com.helix.quant.entitlement.TemplatePointsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.math.BigDecimal;

@Service
public class TemplateService {
    private final TemplateRepository repository;
    private final StrategyService strategyService;
    private final TemplatePointsService templatePoints;

    @Autowired
    public TemplateService(TemplateRepository repository, StrategyService strategyService,
                           TemplatePointsService templatePoints) {
        this.repository = repository;
        this.strategyService = strategyService;
        this.templatePoints = templatePoints;
    }

    TemplateService(TemplateRepository repository, StrategyService strategyService) {
        this(repository, strategyService, null);
    }

    public TemplatePage list(String query, String riskLevel, String cursor, int pageSize) {
        return repository.find(query, riskLevel, cursor, pageSize);
    }

    public Template get(String templateId) {
        if (templateId == null || templateId.isBlank()) {
            throw new TemplateValidationException("模板标识不能为空");
        }
        return repository.findById(templateId).orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

    public Template getVersion(String templateId, String versionId) {
        if (templateId == null || templateId.isBlank() || versionId == null || versionId.isBlank()) {
            throw new TemplateValidationException("模板版本标识不能为空");
        }
        return repository.findVersionById(templateId, versionId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

    public StrategyCreated cloneTemplate(String ownerId, String templateId) {
        TemplateCloneSource source = repository.findCloneSource(templateId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
        if (source.code() == null || source.code().isBlank()) {
            throw new TemplateCloneUnavailableException(templateId);
        }
        CreateStrategyRequest request = new CreateStrategyRequest(
                source.template().name(), null, null, source.code(), Map.of());
        return strategyService.createFromTemplate(ownerId, request, source.templateVersionId());
    }

    @Transactional
    public StrategyCreated cloneTemplateVersion(String ownerId, String templateId, String versionId,
                                                String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new TemplateValidationException("克隆请求缺少 Idempotency-Key");
        }
        if (templatePoints != null) {
            var existingStrategy = templatePoints.findCloneStrategyByIdempotency(idempotencyKey);
            if (existingStrategy.isPresent()) {
                var detail = strategyService.get(ownerId, existingStrategy.get());
                return new StrategyCreated(detail.id(), detail.name(), detail.strategyType(), detail.status(),
                        detail.currentVersionId(), detail.versionNo(), detail.codeHash(), detail.updatedAt());
            }
        }
        TemplateCloneSource source = repository.findCloneSource(templateId, versionId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
        if (source.code() == null || source.code().isBlank()) {
            throw new TemplateCloneUnavailableException(templateId);
        }
        StrategyCreated created = strategyService.createFromTemplate(ownerId,
                new CreateStrategyRequest(source.template().name(), null, null, source.code(), Map.of()),
                source.templateVersionId());
        if (templatePoints != null && source.authorId() != null && source.clonePricePoints() != null
                && source.clonePricePoints().signum() > 0) {
            templatePoints.transferClonePoints(ownerId, source.authorId(), source.templateVersionId(), created.id(),
                    source.clonePricePoints(), idempotencyKey);
        } else if (templatePoints != null) {
            templatePoints.transferClonePoints(ownerId, source.authorId() == null ? ownerId : source.authorId(),
                    source.templateVersionId(), created.id(), BigDecimal.ZERO, idempotencyKey);
        }
        return created;
    }
}
