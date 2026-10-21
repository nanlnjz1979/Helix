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

/**
 * 模板读取与克隆服务。
 *
 * <p>克隆把模板源码复制为当前用户的一份新策略（调用 {@link StrategyService#createFromTemplate}），
 * 并按模板价格在克隆者与作者之间结算积分。带幂等键的克隆在重复请求时直接返回首次结果。</p>
 */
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

    // 测试用构造：不启用积分结算。
    TemplateService(TemplateRepository repository, StrategyService strategyService) {
        this(repository, strategyService, null);
    }

    /** 分页列出模板，支持按名称模糊、风险等级与状态过滤。 */
    public TemplatePage list(String query, String riskLevel, String status, String cursor, int pageSize) {
        return repository.find(query, riskLevel, status, cursor, pageSize);
    }

    /** 取模板当前可见版本；不存在时抛 {@link TemplateNotFoundException}。 */
    public Template get(String templateId) {
        if (templateId == null || templateId.isBlank()) {
            throw new TemplateValidationException("模板标识不能为空");
        }
        return repository.findById(templateId).orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

    /** 取指定版本；不存在时抛 {@link TemplateNotFoundException}。 */
    public Template getVersion(String templateId, String versionId) {
        if (templateId == null || templateId.isBlank() || versionId == null || versionId.isBlank()) {
            throw new TemplateValidationException("模板版本标识不能为空");
        }
        return repository.findVersionById(templateId, versionId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

    /**
     * 克隆模板的最新发布版本。
     *
     * <p>与 {@link #cloneTemplateVersion} 走同一条结算路径：按最新发布版本的价格在克隆者与作者之间
     * 转移积分。这里曾经是一条独立的「不结算积分」捷径，而前端克隆页调的正是它——克隆价大于 0 的
     * 模板因此可以被免费复制，作者分账与 clone_count 恒为 0。</p>
     */
    @Transactional
    public StrategyCreated cloneTemplate(String ownerId, String templateId, String idempotencyKey) {
        TemplateCloneSource source = repository.findCloneSource(templateId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
        return cloneResolved(ownerId, source, idempotencyKey);
    }

    /**
     * 克隆指定模板版本，带幂等键。
     *
     * <p>幂等：若该 {@code idempotencyKey} 已产生过派生策略，直接返回该策略的当前快照，不重复创建、不重复结算。
     * 结算规则：价格为正时在克隆者与作者之间转移积分；价格为零（或作者为空）时按零价记账（含自克隆场景）。</p>
     */
    @Transactional
    public StrategyCreated cloneTemplateVersion(String ownerId, String templateId, String versionId,
                                                String idempotencyKey) {
        TemplateCloneSource source = repository.findCloneSource(templateId, versionId)
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
        return cloneResolved(ownerId, source, idempotencyKey);
    }

    /**
     * 两个克隆入口共用的建策略与结算逻辑。
     *
     * <p>刻意写成私有方法、由两个公开入口各自调用，而不是让 {@code cloneTemplate} 调用
     * {@code cloneTemplateVersion}：同类内部调用不经过 Spring 代理，{@code @Transactional} 会失效，
     * 建策略与积分结算就会落进两个事务。</p>
     */
    private StrategyCreated cloneResolved(String ownerId, TemplateCloneSource source, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new TemplateValidationException("克隆请求缺少 Idempotency-Key");
        }
        // 幂等短路：命中历史记录则直接返回首次派生出的策略。
        if (templatePoints != null) {
            var existingStrategy = templatePoints.findCloneStrategyByIdempotency(idempotencyKey);
            if (existingStrategy.isPresent()) {
                var detail = strategyService.get(ownerId, existingStrategy.get());
                return new StrategyCreated(detail.id(), detail.name(), detail.strategyType(), detail.status(),
                        detail.currentVersionId(), detail.versionNo(), detail.codeHash(), detail.updatedAt());
            }
        }
        if (source.code() == null || source.code().isBlank()) {
            throw new TemplateCloneUnavailableException(source.template().id());
        }
        StrategyCreated created = strategyService.createFromTemplate(ownerId,
                new CreateStrategyRequest(source.template().name(), null, null, source.code(), Map.of()),
                source.templateVersionId());
        if (templatePoints != null && source.authorId() != null && source.clonePricePoints() != null
                && source.clonePricePoints().signum() > 0) {
            templatePoints.transferClonePoints(ownerId, source.authorId(), source.templateVersionId(), created.id(),
                    source.clonePricePoints(), idempotencyKey);
        } else if (templatePoints != null) {
            // 零价/无作者：仍记一笔零额流水以占位幂等键，作者缺失时按克隆者自身记账。
            templatePoints.transferClonePoints(ownerId, source.authorId() == null ? ownerId : source.authorId(),
                    source.templateVersionId(), created.id(), BigDecimal.ZERO, idempotencyKey);
        }
        return created;
    }
}
