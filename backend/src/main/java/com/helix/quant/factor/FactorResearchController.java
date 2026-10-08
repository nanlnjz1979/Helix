package com.helix.quant.factor;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * 因子研究对外 REST 接口。
 *
 * <p>所有端点均从认证主体取 owner（用户 ID），并在服务调用前用 {@link PermissionChecker} 做
 * 权限校验：读取类需要 {@code FACTOR_RESEARCH_READ}，创建/取消类需要 {@code FACTOR_RESEARCH_CREATE}。
 * 归属隔离由 service 的 owner 过滤保证，越权访问表现为 404。</p>
 */
@RestController
@RequestMapping("/api/v1")
public class FactorResearchController {
    private final FactorResearchService service;
    private final PermissionChecker permissions;

    public FactorResearchController(FactorResearchService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/factors")
    public List<Map<String, Object>> listFactors(Authentication authentication) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        return service.listFactors(owner);
    }

    @PostMapping("/factors")
    public ResponseEntity<Map<String, Object>> createFactor(Authentication authentication,
                                                             @RequestBody FactorDefinitionRequest request) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_CREATE");
        Map<String, Object> factor = service.createFactor(owner, request);
        return ResponseEntity.created(URI.create("/api/v1/factors/" + factor.get("factorId"))).body(factor);
    }

    @GetMapping("/factors/{factorId}")
    public Map<String, Object> getFactor(Authentication authentication, @PathVariable String factorId) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        return service.getFactor(owner, factorId);
    }

    @GetMapping("/factors/{factorId}/versions")
    public List<Map<String, Object>> listVersions(Authentication authentication, @PathVariable String factorId) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        return service.listVersions(owner, factorId);
    }

    @PostMapping("/factors/{factorId}/versions")
    public Map<String, Object> createVersion(Authentication authentication, @PathVariable String factorId,
                                             @RequestBody FactorDefinitionRequest request) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_CREATE");
        return service.createVersion(owner, factorId, request);
    }

    // 提交运行是异步的：返回 202 + Location 指向运行详情，结果经回调异步写入。
    @PostMapping("/factor-research/runs")
    public ResponseEntity<Map<String, Object>> createRun(Authentication authentication,
                                                         @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                         @RequestBody FactorResearchRunRequest request) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_CREATE");
        Map<String, Object> run = service.createRun(owner, idempotencyKey, request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/factor-research/runs/" + run.get("runId"))).body(run);
    }

    // 组合回测同样异步：202 + Location 指向同一运行详情端点。
    @PostMapping("/factor-research/portfolio-runs")
    public ResponseEntity<Map<String, Object>> createPortfolioRun(
            Authentication authentication,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody FactorPortfolioRunRequest request) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_CREATE");
        Map<String, Object> run = service.createPortfolioRun(owner, idempotencyKey, request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/factor-research/runs/" + run.get("runId"))).body(run);
    }

    @GetMapping("/factor-research/runs")
    public List<Map<String, Object>> listRuns(Authentication authentication) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        return service.listRuns(owner);
    }

    @GetMapping("/factor-research/runs/{runId}")
    public Map<String, Object> getRun(Authentication authentication, @PathVariable String runId) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        return service.getRun(owner, runId);
    }

    // 结果未就绪时把 service 的 IllegalStateException 映射为 409 RESULT_NOT_READY。
    @GetMapping("/factor-research/runs/{runId}/result")
    public ResponseEntity<Map<String, Object>> getResult(Authentication authentication, @PathVariable String runId) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_READ");
        try { return ResponseEntity.ok(service.getResult(owner, runId)); }
        catch (IllegalStateException pending) { return ResponseEntity.status(409).body(Map.of("code", "RESULT_NOT_READY")); }
    }

    // 取消为异步受理：202 表示已记录取消意图，实际终态由回调确认。
    @PostMapping("/factor-research/runs/{runId}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(Authentication authentication, @PathVariable String runId) {
        String owner = owner(authentication);
        permissions.requirePermission(owner, "FACTOR_RESEARCH_CREATE");
        return ResponseEntity.accepted().body(service.cancel(owner, runId));
    }

    // 从认证主体取用户 ID；主体缺失或类型不符视为未认证。
    private static String owner(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new IllegalStateException("认证主体缺失");
        }
        return principal.userId();
    }
}
