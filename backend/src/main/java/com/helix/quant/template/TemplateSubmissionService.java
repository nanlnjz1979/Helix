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

/**
 * 模板提交服务：草稿/版本创建、提交审核与查询。
 *
 * <p>所有校验都依赖"当前生效政策"（{@link TemplatePolicy}）；提交审核时会先扣留发布费（hold），
 * 通过/驳回时再由审核侧结算或退还。</p>
 */
@Service
public class TemplateSubmissionService {
    private final TemplateSubmissionRepository repository;
    private final TemplatePointsService points;

    public TemplateSubmissionService(TemplateSubmissionRepository repository, TemplatePointsService points) {
        this.repository = repository;
        this.points = points;
    }

    /** 列出当前用户提交的模板及版本。 */
    public List<TemplateSubmissionResponse> mine(String ownerId) {
        requireUser(ownerId);
        return repository.findMine(ownerId);
    }

    /** 创建模板草稿：按当前政策校验后落库。 */
    public TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        validate(request, policy);
        return repository.createDraft(ownerId, normalized(request), policy);
    }

    /** 在已有模板下追加新版本，同样按当前政策校验。 */
    public TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                                     TemplateSubmissionRequest request) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        validate(request, policy);
        return repository.createVersion(ownerId, templateId, normalized(request), policy);
    }

    /** 提交审核：先扣留发布费（hold），再由仓储把版本置为 {@code reviewing}；两步同事务。 */
    @Transactional
    public TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId) {
        requireUser(ownerId);
        TemplatePolicy policy = repository.currentPolicy();
        points.holdPublishFee(ownerId, versionId, policy.publishFeePoints());
        return repository.submitReview(ownerId, templateId, versionId, policy);
    }

    /**
     * 撤回审核中的版本：先由仓储把版本退回 {@code draft} 并清掉待审记录，再退还提交时冻结的发布费。
     *
     * <p>两步必须在同一个事务里：退款失败要连同状态回退一起回滚，否则会留下
     * 「版本回到草稿、积分却还冻着」的中间态。仓储侧只放行 {@code reviewing} 状态。</p>
     */
    @Transactional
    public TemplateSubmissionResponse withdrawReview(String ownerId, String templateId, String versionId) {
        requireUser(ownerId);
        TemplateSubmissionResponse response = repository.withdrawReview(ownerId, templateId, versionId);
        points.refundPublishFee(ownerId, versionId, "template_withdrawn");
        return response;
    }

    /** 删除草稿/驳回版本；是否可删由仓储按状态判定。 */
    public void deleteVersion(String ownerId, String templateId, String versionId) {
        requireUser(ownerId);
        repository.deleteVersion(ownerId, templateId, versionId);
    }

    /** 查看某模板的审核流水。 */
    public List<TemplateSubmission> reviews(String ownerId, String templateId) {
        requireUser(ownerId);
        if (templateId == null || templateId.isBlank()) throw new TemplateValidationException("模板标识不能为空");
        return repository.findReviews(ownerId, templateId);
    }

    /** 规范化标签：去空、去重（保序）、转小写，并去除名称首尾空白。 */
    private TemplateSubmissionRequest normalized(TemplateSubmissionRequest request) {
        List<String> tags = new ArrayList<>(new LinkedHashSet<>(request.tags() == null ? List.of() : request.tags().stream()
                .map(value -> value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT))
                .filter(value -> !value.isBlank()).toList()));
        return new TemplateSubmissionRequest(request.name().trim(), request.description(), tags,
                request.riskLevel(), request.language(), request.sdkType(), request.minimumSdkVersion(), request.code(),
                request.parameterSchema(), request.clonePricePoints());
    }

    /** 提交前的字段与政策校验：名称、代码规模、标签限制、克隆价区间。 */
    private void validate(TemplateSubmissionRequest request, TemplatePolicy policy) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new TemplateValidationException("模板名称不能为空");
        }
        if (request.name().length() > 160) throw new TemplateValidationException("模板名称不能超过 160 个字符");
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

    /** 校验用户标识非空。 */
    private void requireUser(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) throw new TemplateValidationException("用户标识不能为空");
    }
}
