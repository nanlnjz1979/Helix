package com.helix.quant.strategy;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import com.helix.quant.entitlement.PermissionChecker;

@RestController
@RequestMapping("/api/v1/strategies")
public class StrategyController {
    private final StrategyService service;
    private final PermissionChecker permissions;
    private final StrategyCompiler compiler;

    @Autowired
    public StrategyController(StrategyService service, PermissionChecker permissions, StrategyCompiler compiler) {
        this.service = service;
        this.permissions = permissions;
        this.compiler = compiler;
    }

    public StrategyController(StrategyService service, PermissionChecker permissions) {
        this(service, permissions, (code, entryPoint) -> {
            throw new IllegalStateException("策略编译器未配置");
        });
    }

    StrategyController(StrategyService service) {
        this(service, (userId, permission) -> { });
    }

    @GetMapping
    public StrategyPage list(Authentication authentication,
                             @RequestParam(defaultValue = "50") int pageSize) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.list(principal.userId(), pageSize);
    }

    @PostMapping
    public ResponseEntity<StrategyCreated> create(Authentication authentication,
                                                   @RequestBody CreateStrategyRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.create(principal.userId(), request));
    }

    @GetMapping("/{strategyId}")
    public StrategyDetail get(Authentication authentication,
                              @org.springframework.web.bind.annotation.PathVariable String strategyId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.get(principal.userId(), strategyId);
    }

    @GetMapping("/{strategyId}/versions")
    public StrategyVersionPage listVersions(Authentication authentication,
                                             @org.springframework.web.bind.annotation.PathVariable String strategyId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.listVersions(principal.userId(), strategyId);
    }

    @org.springframework.web.bind.annotation.PatchMapping("/{strategyId}")
    public StrategyUpdated update(Authentication authentication,
                                  @org.springframework.web.bind.annotation.PathVariable String strategyId,
                                  @RequestBody UpdateStrategyRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return service.update(principal.userId(), strategyId, request);
    }

    @PostMapping("/{strategyId}/compile")
    public StrategyCompileResult compile(Authentication authentication,
                                         @org.springframework.web.bind.annotation.PathVariable String strategyId,
                                         @RequestBody StrategyCompileRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        service.get(principal.userId(), strategyId);
        if (request == null || request.code() == null || request.code().isBlank()) {
            throw new StrategyValidationException("策略代码不能为空");
        }
        String entryPoint = request.entryPoint() == null || request.entryPoint().isBlank()
                ? "qwesdk_callback_v1"
                : request.entryPoint();
        if (!entryPoint.equals("qwesdk_callback_v1") && !entryPoint.equals("qwesdk_script_v1")) {
            throw new StrategyValidationException("不支持的入口类型");
        }
        return compiler.compile(request.code(), entryPoint);
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
