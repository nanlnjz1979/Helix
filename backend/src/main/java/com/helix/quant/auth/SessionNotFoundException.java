package com.helix.quant.auth;

public class SessionNotFoundException extends RuntimeException {
    public SessionNotFoundException(String sessionId) {
        super("会话不存在：" + sessionId);
    }
}
