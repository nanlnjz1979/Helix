package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsOperation;
import com.helix.quant.entitlement.TemplatePointsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class TemplateSubmissionService {
    private final TemplateSubmissionRepository repository;
    private final TemplatePointsService points;

    public TemplateSubmissionService(TemplateSubmissionRepository repository, TemplatePointsService points) {
        this.repository = repository;
        this.points = points;
    }

    public List<TemplateSubmissionResponse> mine(String ownerId) {
        requireUser(ownerId);
        return repository.findMine(ownerId);
    }

    public TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        validate(request, policy);
        return repository.createDraft(ownerId, normalized(request), policy);
    }

    public TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                                     TemplateSubmissionRequest request) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        validate(request, policy);
        return repository.createVersion(ownerId, templateId, normalized(request), policy);
    }

    @Transactional
    public TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        points.holdPublishFee(ownerId, versionId, policy.publishFeePoints());
        return repository.submitReview(ownerId, templateId, versionId, policy);
    }

    public List<TemplateSubmission> reviews(String ownerId, String templateId) {
        requireUser(ownerId);
        if (templateId == null || templateId.isBlank()) throw new TemplateValidationException("模板标识不能为空");
        return repository.findReviews(ownerId, templateId);
    }

    private TemplateSubmissionRequest normalized(TemplateSubmissionRequest request) {
        List<String> tags = new ArrayList<>(new LinkedHashSet<>(request.tags() == null ? List.of() : request.tags().stream()
                .map(value -> value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT))
                .filter(value -> !value.isBlank()).toList()));
        return new TemplateSubmissionRequest(request.name().trim(), request.description(), request.typeId(), tags,
                request.riskLevel(), request.language(), request.sdkType(), request.minimumSdkVersion(), request.code(),
                request.parameterSchema(), request.clonePricePoints());
    }

    private void validate(TemplateSubmissionRequest request, TemplatePolicy policy) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new TemplateValidationException("模板名称不能为空");
        }
        if (request.name().length() > 160) throw new TemplateValidationException("模板名称不能超过 160 个字符");
        if (request.typeId() == null || request.typeId().isBlank() || !repository.activeTypeExists(request.typeId())) {
            throw new TemplateValidationException("模板类型不存在或已停用");
        }
        if (request.code() == null || request.code().isBlank()) throw new TemplateValidationException("模板代码不能为空");
        if (request.code().getBytes(StandardCharsets.UTF_8).length > 1_000_000) {
            throw new TemplateValidationException("模板代码不能超过 1 MB");
        }
        List<String> tags = request.tags() == null ? List.of() : request.tags().stream().filter(value -> value != null && !value.isBlank()).toList();
        if (tags.size() > policy.maxTagCount()) throw new TemplateValidationException("模板标签数量超过政策限制");
        if (tags.stream().anyMatch(value -> value.trim().length() > policy.maxTagLength())) {
            throw new TemplateValidationException("模板标签长度超过政策限制");
        }
        BigDecimal price = request.clonePricePoints();
        if (price == null || price.compareTo(policy.clonePriceMin()) < 0 || price.compareTo(policy.clonePriceMax()) > 0) {
            throw new TemplateValidationException("模板克隆价格超出管理员配置范围");
        }
    }

    private void requireUser(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) throw new TemplateValidationException("用户标识不能为空");
    }
}
