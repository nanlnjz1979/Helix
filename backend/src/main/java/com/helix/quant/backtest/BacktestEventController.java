package com.helix.quant.backtest;

import org.springframework.http.ResponseEntity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/backtests")
public class BacktestEventController {
    private final BacktestEventService service;

    public BacktestEventController(BacktestEventService service) {
        this.service = service;
    }

    @PostMapping("/{runId}/events")
    public ResponseEntity<BacktestEventAcceptance> accept(@PathVariable String runId,
                                                          @RequestBody BacktestEvent event,
                                                          HttpServletRequest request) {
        return ResponseEntity.accepted().body(service.accept(runId, event));
    }
}
