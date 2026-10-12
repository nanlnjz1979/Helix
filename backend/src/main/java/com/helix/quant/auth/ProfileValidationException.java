package com.helix.quant.auth;

/**
 * 用户资料校验失败（用户名格式、姓名长度、手机号格式等）。
 *
 * <p>由 {@link AuthExceptionHandler} 映射为 422 {@code PROFILE_INVALID}；消息可直接回显给用户。</p>
 */
public class ProfileValidationException extends RuntimeException {
    public ProfileValidationException(String message) {
        super(message);
    }
}
