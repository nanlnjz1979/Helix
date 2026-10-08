package com.helix.quant.template;

import java.util.List;

/**
 * 模板审核契约（面向管理员）。
 *
 * <p>审核流转：{@code reviewing} → {@code published}（通过）/ {@code rejected}（驳回）；
 * {@code published} → {@code offline}（下线）。变更方法均会写审计日志。</p>
 */
public interface TemplateReviewRepository {
    /** 列出全部待审（{@code reviewing}）版本，按提交时间正序。 */
    List<TemplateReviewRecord> findReviewing();

    /** 取版本记录并加行锁（{@code FOR UPDATE}），供审核决定前读取；不存在时抛 {@link TemplateNotFoundException}。 */
    TemplateReviewRecord findForUpdate(String templateId, String versionId);

    /** 审核通过：版本置为已发布。 */
    TemplateReviewRecord approve(String actorId, TemplateReviewRecord review);

    /** 审核驳回：版本置为已驳回并记录原因。 */
    TemplateReviewRecord reject(String actorId, TemplateReviewRecord review, String reason);

    /** 下线已发布版本。 */
    TemplateReviewRecord offline(String actorId, TemplateReviewRecord review, String reason);
}
