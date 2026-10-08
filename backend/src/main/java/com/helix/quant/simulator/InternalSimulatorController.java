package com.helix.quant.simulator;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部回调入口：接收 Execution Gateway 回传的单日推进结果。
 *
 * <p>路径前缀 {@code /internal/...}，面向服务间调用（由内部签名校验保护），非终端用户 API，
 * 因此不做用户鉴权。受理是幂等的：对同一推进的重复回调返回 {@code duplicate=true}。</p>
 */
@RestController
@RequestMapping("/internal/v1/simulator/advances")
public class InternalSimulatorController {
    private final SimulatorAdvanceService service;

    public InternalSimulatorController(SimulatorAdvanceService service) {
        this.service = service;
    }

    /**
     * 受理某次推进的结果回调。
     *
     * @param advanceId 推进 ID（须与回调体中的 advanceId 一致）
     * @return 202 Accepted 及受理结果
     */
    @PostMapping("/{advanceId}/result")
    public ResponseEntity<SimulatorAdvanceAcceptance> accept(@PathVariable String advanceId,
                                                             @RequestBody SimulatorAdvanceResult result) {
        return ResponseEntity.accepted().body(service.accept(advanceId, result));
    }
}
