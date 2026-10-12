package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 面向普通用户的策略分类只读接口（{@code /api/v1/strategy-categories}）。
 *
 * <p>与管理端的 {@link StrategyCategoryController}（{@code /api/v1/admin/strategy-categories}）分开：
 * 这里只需登录、不需任何管理员权限，且只返回对用户可见（{@code public}）的分类。用户不能修改分类，
 * 策略归类由管理员在分类页完成（见《Helix策略类型统一方案》§6-1）。</p>
 */
@RestController
@RequestMapping("/api/v1/strategy-categories")
public class UserStrategyCategoryController {
    private final StrategyCategoryService service;

    public UserStrategyCategoryController(StrategyCategoryService service) {
        this.service = service;
    }

    /** 列出对普通用户可见的分类（扁平 + 标签全集）。 */
    @GetMapping
    public StrategyCategoryList list(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return service.listVisible();
    }
}
