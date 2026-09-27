package com.helix.quant.entitlement;

public class PermissionDeniedException extends RuntimeException {
    private final String permission;

    public PermissionDeniedException(String permission) {
        super("当前账号没有执行该操作的权限");
        this.permission = permission;
    }

    public String permission() {
        return permission;
    }
}
