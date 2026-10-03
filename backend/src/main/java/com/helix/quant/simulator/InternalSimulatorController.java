package com.helix.quant.simulator;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/simulator/advances")
public class InternalSimulatorController {
    private final SimulatorAdvanceService service;

    public InternalSimulatorController(SimulatorAdvanceService service) {
        this.service = service;
    }

    @PostMapping("/{advanceId}/result")
    public ResponseEntity<SimulatorAdvanceAcceptance> accept(@PathVariable String advanceId,
                                                             @RequestBody SimulatorAdvanceResult result) {
        return ResponseEntity.accepted().body(service.accept(advanceId, result));
    }
}
