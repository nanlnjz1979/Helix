package com.helix.quant.auth;

/**
 * 用户自助改密失败（当前口令不正确、新口令不符合强度要求等）。
 *
 * <p>由 {@link AuthExceptionHandler} 映射为 422 {@code PASSWORD_CHANGE_INVALID}；
 * 与认证失败不同，这里的消息需要回显给用户（例如「当前密码不正确」），否则无从纠正。</p>
 */
public class PasswordChangeValidationException extends RuntimeException {
    public PasswordChangeValidationException(String message) {
        super(message);
    }
}
