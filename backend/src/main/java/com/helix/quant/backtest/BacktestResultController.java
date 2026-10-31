package com.helix.quant.backtest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 回测结果回传入口（内部接口）。
 *
 * <p>由执行侧（Execution Gateway / Celery worker）在回测结束后调用，把 {@link BacktestResult}
 * 提交到 {@code POST /internal/v1/backtests/{runId}/result}。路径以 {@code /internal/v1/} 开头，
 * 由 {@link InternalSignatureFilter} 做 HMAC 签名校验，不经过面向用户的认证与鉴权。
 *
 * <p>接收即返回 202；格式校验、幂等落库与运行状态推进由 {@link BacktestResultService#accept} 完成。
 */
@RestController
@RequestMapping("/internal/v1/backtests")
public class BacktestResultController {
    private final BacktestResultService service;

    public BacktestResultController(BacktestResultService service) { this.service = service; }

    /**
     * 接收一次回测结果回传。
     *
     * @param runId  回测运行 ID，须与 {@code result.runId()} 一致，否则校验失败
     * @param result 执行侧产出的结果（含状态、指标、交易/持仓明细、artifact 元数据与 payload 摘要）
     * @return 202，body 为 {@link BacktestResultAcceptance}；duplicate 表示幂等命中，ignored 表示迟到结果
     *         已被其他终态赢家拦截
     */
    @PostMapping("/{runId}/result")
    public ResponseEntity<BacktestResultAcceptance> accept(@PathVariable String runId,
                                                            @RequestBody BacktestResult result) {
        return ResponseEntity.accepted().body(service.accept(runId, result));
    }
}
