package com.helix.quant.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时按配置执行一次管理员 bootstrap 或 bootstrap 恢复（默认均关闭）。
 * 未开启 helix.auth.bootstrap.enabled 时不做任何事；恢复模式（reset）需额外提供 reset nonce；
 * 正常 bootstrap 在已完成时直接跳过；配置缺失时抛 IllegalStateException 使启动失败（fail-fast）。
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {
    private final AdminBootstrapService service;
    private final boolean enabled;
    private final boolean resetEnabled;
    private final String email;
    private final String password;
    private final String resetNonce;

    public AdminBootstrapRunner(
            AdminBootstrapService service,
            @Value("${helix.auth.bootstrap.enabled:false}") boolean enabled,
            @Value("${helix.auth.bootstrap.email:}") String email,
            @Value("${helix.auth.bootstrap.password:}") String password) {
        this(service, enabled, false, email, password, "");
    }

    @Autowired
    public AdminBootstrapRunner(
            AdminBootstrapService service,
            @Value("${helix.auth.bootstrap.enabled:false}") boolean enabled,
            @Value("${helix.auth.bootstrap.reset:false}") boolean resetEnabled,
            @Value("${helix.auth.bootstrap.email:}") String email,
            @Value("${helix.auth.bootstrap.password:}") String password,
            @Value("${helix.auth.bootstrap.reset-nonce:}") String resetNonce) {
        this.service = service;
        this.enabled = enabled;
        this.resetEnabled = resetEnabled;
        this.email = email;
        this.password = password;
        this.resetNonce = resetNonce;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        if (resetEnabled) {
            if (missing(email) || missing(password) || missing(resetNonce)) {
                throw new IllegalStateException("管理员 bootstrap 恢复已开启，但邮箱、密码或 reset nonce 未配置");
            }
            service.reset(email, password, resetNonce);
            return;
        }
        if (service.isBootstrapped()) return;
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException("管理员 bootstrap 已开启，但邮箱或密码未配置");
        }
        service.bootstrap(email, password);
    }

    private static boolean missing(String value) { return value == null || value.isBlank(); }
}
