package com.helix.quant.auth;

/** 目标会话不存在或不属于当前用户时抛出（合并原因以免越权探测他人会话）。 */
public class SessionNotFoundException extends RuntimeException {
    public SessionNotFoundException(String sessionId) {
        super("会话不存在：" + sessionId);
    }
}
