package com.helix.quant.entitlement;

/** 用户缺少执行某操作所需权限时抛出，携带缺失的权限标识。 */
public class PermissionDeniedException extends RuntimeException {
    // 缺失的权限标识，便于定位与日志
    private final String permission;

    public PermissionDeniedException(String permission) {
        super("当前账号没有执行该操作的权限");
        this.permission = permission;
    }

    public String permission() {
        return permission;
    }
}
