package com.helix.quant.backtest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/backtests")
public class BacktestResultController {
    private final BacktestResultService service;

    public BacktestResultController(BacktestResultService service) { this.service = service; }

    @PostMapping("/{runId}/result")
    public ResponseEntity<BacktestResultAcceptance> accept(@PathVariable String runId,
                                                            @RequestBody BacktestResult result) {
        return ResponseEntity.accepted().body(service.accept(runId, result));
    }
}
