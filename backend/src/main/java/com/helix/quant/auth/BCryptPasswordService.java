package com.helix.quant.auth;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * PasswordService 的 BCrypt 实现。
 * 强度因子 12（2^12 轮），在安全与登录延迟间折中；同一口令每次哈希因随机盐而结果不同。
 */
@Service
public class BCryptPasswordService implements PasswordService {
    // 强度 12：越高越抗暴力破解但登录越慢，调整需评估登录链路延迟。
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String passwordHash) {
        return encoder.matches(rawPassword, passwordHash);
    }
}
