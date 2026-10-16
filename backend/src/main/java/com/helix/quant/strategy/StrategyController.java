package com.helix.quant.strategy;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import com.helix.quant.entitlement.PermissionChecker;

/**
 * 策略管理的 REST 入口（{@code /api/v1/strategies}）。
 *
 * <p>除列表外均要求登录，并按操作类型校验权限：读操作需 {@code STRATEGY_READ}，
 * 写操作（创建/更新/删除/编译）需 {@code STRATEGY_WRITE}。所有操作以当前登录用户为归属人，
 * 越权访问他人策略由下层按 owner 过滤兜底。</p>
 */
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

    // 未注入编译器时的兜底构造：任何编译调用都抛异常。
    public StrategyController(StrategyService service, PermissionChecker permissions) {
        this(service, permissions, (code, entryPoint) -> {
            throw new IllegalStateException("策略编译器未配置");
        });
    }

    // 测试用构造：权限校验为空操作。
    StrategyController(StrategyService service) {
        this(service, (userId, permission) -> { });
    }

    /** 分页列出当前用户的策略。 */
    @GetMapping
    public StrategyPage list(Authentication authentication,
                             @RequestParam(defaultValue = "50") int pageSize) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.list(principal.userId(), pageSize);
    }

    /** 创建策略，成功返回 201 与创建结果。 */
    @PostMapping
    public ResponseEntity<StrategyCreated> create(Authentication authentication,
                                                   @RequestBody CreateStrategyRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.create(principal.userId(), request));
    }

    /** 获取指定策略详情（仅限本人策略）。 */
    @GetMapping("/{strategyId}")
    public StrategyDetail get(Authentication authentication,
                              @org.springframework.web.bind.annotation.PathVariable String strategyId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.get(principal.userId(), strategyId);
    }

    /** 列出指定策略的全部历史版本。 */
    @GetMapping("/{strategyId}/versions")
    public StrategyVersionPage listVersions(Authentication authentication,
                                             @org.springframework.web.bind.annotation.PathVariable String strategyId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return service.listVersions(principal.userId(), strategyId);
    }

    /** 更新策略（追加新版本并切换当前版本）。 */
    @org.springframework.web.bind.annotation.PatchMapping("/{strategyId}")
    public StrategyUpdated update(Authentication authentication,
                                  @org.springframework.web.bind.annotation.PathVariable String strategyId,
                                  @RequestBody UpdateStrategyRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        return service.update(principal.userId(), strategyId, request);
    }

    /** 软删除策略，成功返回 204。 */
    @DeleteMapping("/{strategyId}")
    public ResponseEntity<Void> delete(Authentication authentication,
                                        @org.springframework.web.bind.annotation.PathVariable String strategyId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_WRITE");
        service.delete(principal.userId(), strategyId);
        return ResponseEntity.noContent().build();
    }

    /**
     * 编译指定策略的源码。
     *
     * <p>先确认该策略归属当前用户（{@code service.get}），再交给 {@link #compileWithContract} 校验入口契约。</p>
     */
    @PostMapping("/{strategyId}/compile")
    public StrategyCompileResult compile(Authentication authentication,
                                         @org.springframework.web.bind.annotation.PathVariable String strategyId,
                                         @RequestBody StrategyCompileRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        service.get(principal.userId(), strategyId);
        return compileWithContract(request);
    }

    /**
     * 编译**尚未保存**的草稿代码（新建策略时用）。
     *
     * <p>与 {@link #compile} 的区别：没有 strategyId，因此不做归属校验、也不落库——纯粹是「边写边检查」。
     * 入口契约白名单与 {@link #compile} 完全一致。</p>
     */
    @PostMapping("/compile")
    public StrategyCompileResult compileDraft(Authentication authentication,
                                              @RequestBody StrategyCompileRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "STRATEGY_READ");
        return compileWithContract(request);
    }

    /**
     * 编译的共用校验：代码非空 + 入口契约白名单。
     *
     * <p>入口缺省为 {@code qwesdk_callback_v1}；脚本式只有一个入口 {@code qwesdk_script}，
     * 历史值 {@code qwesdk_script_v1}/{@code qwesdk_script_v2} 作别名接受并归一——策略
     * 编辑器要能打开用旧入口保存的策略。</p>
     */
    private StrategyCompileResult compileWithContract(StrategyCompileRequest request) {
        if (request == null || request.code() == null || request.code().isBlank()) {
            throw new StrategyValidationException("策略代码不能为空");
        }
        return compiler.compile(request.code(), normalizeEntryPoint(request.entryPoint()));
    }

    /**
     * 入口归一：缺省回调式，历史脚本入口别名归一到 {@code qwesdk_script}。
     *
     * <p>归一放在这一层而不是只做白名单判断，是为了让编译结果里回显的入口与运行时
     * 使用的一致——旧值只是读入兼容，不再作为语义载体。</p>
     */
    static String normalizeEntryPoint(String value) {
        if (value == null || value.isBlank()) {
            return "qwesdk_callback_v1";
        }
        String normalized = value.trim();
        if (normalized.equals("qwesdk_script_v1") || normalized.equals("qwesdk_script_v2")) {
            return "qwesdk_script";
        }
        if (!normalized.equals("qwesdk_callback_v1") && !normalized.equals("qwesdk_script")) {
            throw new StrategyValidationException("不支持的入口类型");
        }
        return normalized;
    }

    /** 从认证上下文取出登录主体，未登录则抛认证失败异常。 */
    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
