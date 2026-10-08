package com.helix.quant.factor;

import java.util.Map;

/**
 * 因子研究执行网关客户端抽象。Helix 侧只依赖此接口提交/取消任务，具体实现（HTTP 或空实现）
 * 由装配条件决定；网关不可用时 {@code ObjectProvider} 返回 null，由 service 兜底标记失败。
 */
public interface FactorResearchGatewayClient {
    /** 提交研究运行，返回网关受理后的标识；被网关拒绝时抛 {@link FactorGatewaySubmissionException}。 */
    FactorGatewaySubmission submit(String runId, Map<String, Object> spec);

    /** 请求取消运行；网关拒绝时抛 {@link FactorGatewaySubmissionException}。 */
    void cancel(String runId);
}
