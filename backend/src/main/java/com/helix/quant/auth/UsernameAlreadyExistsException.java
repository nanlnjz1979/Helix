package com.helix.quant.auth;

/**
 * 用户名已被其他账号占用。
 *
 * <p>由 {@link AuthExceptionHandler} 映射为 409 {@code USERNAME_TAKEN}。用户名是公开的展示标识，
 * 这里回显用户名不会泄露账号信息，反而便于用户改一个。</p>
 */
public class UsernameAlreadyExistsException extends RuntimeException {
    public UsernameAlreadyExistsException(String username) {
        super("用户名已被占用：" + username);
    }
}
