package com.helix.quant.factor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 因子研究回调接收端点（内部接口，非用户 API）。
 *
 * <p>路径位于 {@code /internal/v1/**}，由 {@code InternalSignatureFilter} 以
 * {@code X-Helix-Internal-Signature}（对原始 body 的 HMAC）鉴权，网关（QWeSDK）上报事件与最终结果。
 * 两个端点都返回 202，表示「已受理」，幂等与顺序保证在 service 层实现。</p>
 */
@RestController
@RequestMapping("/internal/v1/factor-research/runs")
public class FactorResearchCallbackController {
    private final FactorResearchService service;

    public FactorResearchCallbackController(FactorResearchService service) { this.service = service; }

    // 运行过程中的阶段/进度事件上报（queued/running/failed/cancelled 等）。
    @PostMapping("/{runId}/events")
    public ResponseEntity<Map<String, Object>> acceptEvent(@PathVariable String runId,
                                                            @RequestBody Map<String, Object> event) {
        service.acceptEvent(runId, event);
        return ResponseEntity.accepted().body(Map.of("accepted", true));
    }

    // 最终结果上报（succeeded/failed/cancelled 之一，含 summary/warnings）。
    @PostMapping("/{runId}/result")
    public ResponseEntity<Map<String, Object>> acceptResult(@PathVariable String runId,
                                                            @RequestBody Map<String, Object> result) {
        service.acceptResult(runId, result);
        return ResponseEntity.accepted().body(Map.of("accepted", true));
    }
}
