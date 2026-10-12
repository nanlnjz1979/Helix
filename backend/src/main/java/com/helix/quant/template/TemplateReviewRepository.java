package com.helix.quant.template;

import java.util.List;

/**
 * 模板审核契约（面向管理员）。
 *
 * <p>审核流转：{@code reviewing} → {@code published}（通过）/ {@code rejected}（驳回）；
 * {@code published} → {@code offline}（下线）。变更方法均会写审计日志。</p>
 */
public interface TemplateReviewRepository {
    /**
     * 按版本状态列出队列（摘要，不含源码）。
     *
     * <p>待审（{@code reviewing}）按提交时间<b>正序</b>——先到先审；其余状态按决定时间<b>倒序</b>——
     * 最近处理的排前面。这是两种不同的使用场景：队列关心"谁等最久"，历史关心"我刚做了什么"。</p>
     */
    List<TemplateReviewSummary> findByStatus(String status);

    /** 读取单个版本的完整审核记录（含源码与 Schema），供详情查看；不存在时抛 {@link TemplateNotFoundException}。 */
    TemplateReviewRecord findDetail(String templateId, String versionId);

    /** 取版本记录并加行锁（{@code FOR UPDATE}），供审核决定前读取；不存在时抛 {@link TemplateNotFoundException}。 */
    TemplateReviewRecord findForUpdate(String templateId, String versionId);

    /** 审核通过：版本置为已发布，返回回读后的记录。 */
    TemplateReviewRecord approve(String actorId, TemplateReviewRecord review);

    /** 审核驳回：版本置为已驳回并记录原因，返回回读后的记录。 */
    TemplateReviewRecord reject(String actorId, TemplateReviewRecord review, String reason);

    /** 下线已发布版本，返回回读后的记录。 */
    TemplateReviewRecord offline(String actorId, TemplateReviewRecord review, String reason);
}
