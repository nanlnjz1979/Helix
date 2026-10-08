package com.helix.quant.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 设备注册与管理入口：注册/更新、列出、撤销。
 * 所有操作以当前登录用户为界；撤销时的设备归属校验在 DeviceService 内完成。
 */
@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {
    private final DeviceService service;

    public DeviceController(DeviceService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<RegisteredDevice> register(Authentication authentication,
                                                     @RequestBody DeviceRegistrationRequest request) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(service.register(principal.userId(), request));
    }

    @GetMapping
    public List<RegisteredDevice> list(Authentication authentication) {
        return service.list(principal(authentication).userId());
    }

    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Void> revoke(Authentication authentication, @PathVariable String deviceId) {
        service.revoke(principal(authentication).userId(), deviceId);
        return ResponseEntity.noContent().build();
    }

    private AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
