package com.helix.quant.backtest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 回测事件接收接口（内部回调，供执行侧调用）。
 *
 * <p>{@code POST /internal/v1/backtests/{runId}/events}：请求体为 {@link BacktestEvent}，
 * 返回 202 与接收结果（含是否重复）。内部路径，由内部签名过滤器保护。</p>
 */
@RestController
@RequestMapping("/internal/v1/backtests")
public class BacktestEventController {
    private final BacktestEventService service;

    public BacktestEventController(BacktestEventService service) {
        this.service = service;
    }

    /** 接收一条回测事件并返回接收结果；重复事件幂等返回 duplicate=true。 */
    @PostMapping("/{runId}/events")
    public ResponseEntity<BacktestEventAcceptance> accept(@PathVariable String runId,
                                                          @RequestBody BacktestEvent event) {
        return ResponseEntity.accepted().body(service.accept(runId, event));
    }
}
