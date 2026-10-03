package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/simulator/sessions")
public class SimulatorSessionController {
    private final SimulatorSessionService sessions;
    private final SimulatorAdvanceService advances;
    private final SimulatorQueryService queries;
    private final PermissionChecker permissions;
    private final SimulatorCatchUpJobService catchUpJobs;

    public SimulatorSessionController(SimulatorSessionService sessions,
                                      SimulatorAdvanceService advances,
                                      SimulatorQueryService queries,
                                      PermissionChecker permissions,
                                      SimulatorCatchUpJobService catchUpJobs) {
        this.sessions = sessions;
        this.advances = advances;
        this.queries = queries;
        this.permissions = permissions;
        this.catchUpJobs = catchUpJobs;
    }

    @PostMapping
    public ResponseEntity<SimulatorSessionResponse> create(Authentication authentication,
                                                           @RequestBody CreateSimulatorSessionRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED).body(sessions.create(principal.userId(), request));
    }

    @GetMapping
    public SimulatorSessionList list(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return sessions.list(principal.userId());
    }

    @GetMapping("/{sessionId}")
    public SimulatorSessionResponse get(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return sessions.get(principal.userId(), sessionId);
    }

    @PostMapping("/{sessionId}/start")
    public SimulatorSessionResponse start(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.start(principal.userId(), sessionId);
    }

    @PostMapping("/{sessionId}/pause")
    public SimulatorSessionResponse pause(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.pause(principal.userId(), sessionId);
    }

    @PostMapping("/{sessionId}/stop")
    public SimulatorSessionResponse stop(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(defaultValue = "false") boolean liquidate) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.stop(principal.userId(), sessionId, liquidate);
    }

    @PostMapping("/{sessionId}/advances")
    public ResponseEntity<SimulatorAdvanceResponse> advance(Authentication authentication,
                                                            @PathVariable String sessionId,
                                                            @RequestBody(required = false) CreateSimulatorAdvanceRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(advances.requestAdvance(principal.userId(), sessionId,
                request == null ? new CreateSimulatorAdvanceRequest(null) : request));
    }

    @GetMapping("/{sessionId}/advances")
    public SimulatorAdvanceList advances(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.listAdvances(principal.userId(), sessionId, page, pageSize);
    }

    @PostMapping("/{sessionId}/advances:catchUp")
    public ResponseEntity<SimulatorCatchUpResponse> catchUp(Authentication authentication,
                                                            @PathVariable String sessionId,
                                                            @RequestParam(required = false) Integer maxDays) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(advances.catchUp(principal.userId(), sessionId, maxDays));
    }

    @PostMapping("/{sessionId}/catch-up-jobs")
    public ResponseEntity<SimulatorCatchUpJobCreateResponse> createCatchUpJob(
            Authentication authentication,
            @PathVariable String sessionId,
            @RequestParam(required = false) Integer maxDays) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(catchUpJobs.create(principal.userId(), sessionId, maxDays));
    }

    @GetMapping("/{sessionId}/catch-up-jobs/{jobId}")
    public SimulatorCatchUpJobResponse getCatchUpJob(Authentication authentication,
                                                     @PathVariable String sessionId,
                                                     @PathVariable String jobId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return catchUpJobs.get(principal.userId(), sessionId, jobId);
    }

    @GetMapping("/{sessionId}/advances/{advanceId}")
    public SimulatorAdvanceResponse getAdvance(Authentication authentication,
                                               @PathVariable String sessionId,
                                               @PathVariable String advanceId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return advances.getAdvance(principal.userId(), sessionId, advanceId);
    }

    @GetMapping("/{sessionId}/positions")
    public Map<String, Object> positions(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(required = false) LocalDate date) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.positions(principal.userId(), sessionId, date);
    }

    @GetMapping("/{sessionId}/trades")
    public Map<String, Object> trades(Authentication authentication,
                                      @PathVariable String sessionId,
                                      @RequestParam(required = false) LocalDate tradeDate,
                                      @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.trades(principal.userId(), sessionId, tradeDate, pageSize);
    }

    @GetMapping("/{sessionId}/equity-curve")
    public Map<String, Object> equityCurve(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.equityCurve(principal.userId(), sessionId);
    }

    @GetMapping("/{sessionId}/risk-events")
    public Map<String, Object> riskEvents(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.riskEvents(principal.userId(), sessionId);
    }

    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
