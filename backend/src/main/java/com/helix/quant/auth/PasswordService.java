package com.helix.quant.auth;

/**
 * 口令哈希端口：登录/改密统一走此接口，隔离具体算法实现。
 * 只做单向哈希与校验，明文口令不得持久化或落日志。
 */
public interface PasswordService {
    /** 对明文口令做加盐单向哈希，返回可持久化的哈希串。 */
    String hash(String rawPassword);
    /** 校验明文口令是否与已存哈希匹配；实现须为常数时间比较以避免时序侧信道。 */
    boolean matches(String rawPassword, String passwordHash);
}
