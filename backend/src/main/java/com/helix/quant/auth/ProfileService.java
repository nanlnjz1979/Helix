package com.helix.quant.auth;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

/**
 * 用户展示资料（用户名 / 姓名 / 手机号）的读写与校验。
 *
 * <p>这三项不参与登录与鉴权，登录标识始终是 email，因此邮箱不在此维护。用户名在非空时要求
 * 唯一（大小写不敏感），先查重给出友好提示，并发下由 {@code uq_users_username} 部分唯一索引兜底。</p>
 */
@Service
public class ProfileService {
    /** 用户名长度下限：太短容易和他人撞名，也不便辨认。 */
    static final int USERNAME_MIN_LENGTH = 3;
    static final int USERNAME_MAX_LENGTH = 60;
    static final int FULL_NAME_MAX_LENGTH = 60;
    /** 允许字母（含中文）、数字、下划线与连字符。 */
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[\\p{L}\\p{N}_-]+$");
    /** 中国大陆手机号。 */
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    private final UserRepository users;

    public ProfileService(UserRepository users) {
        this.users = users;
    }

    /**
     * 更新展示资料并返回落库后的用户记录。
     *
     * @throws AuthenticationFailureException 账号不存在
     * @throws ProfileValidationException 字段格式不合法
     * @throws UsernameAlreadyExistsException 用户名被他人占用
     */
    @Transactional
    public UserRecord updateProfile(String userId, UpdateProfileRequest request) {
        UserRecord user = users.findById(userId)
                .orElseThrow(() -> new AuthenticationFailureException("账号不存在"));
        String username = normalize(request == null ? null : request.username());
        String fullName = normalize(request == null ? null : request.fullName());
        String phone = normalize(request == null ? null : request.phone());
        validate(username, fullName, phone);
        if (username != null) {
            users.findByUsername(username)
                    .filter(existing -> !existing.id().equals(user.id()))
                    .ifPresent(existing -> {
                        throw new UsernameAlreadyExistsException(username);
                    });
        }
        try {
            users.updateProfile(userId, username, fullName, phone);
        } catch (DuplicateKeyException exception) {
            // 并发下两个请求同时通过查重，靠唯一索引兜底成同一个业务错误
            throw new UsernameAlreadyExistsException(username);
        }
        return users.findById(userId).orElse(user);
    }

    private static void validate(String username, String fullName, String phone) {
        if (username != null) {
            if (username.length() < USERNAME_MIN_LENGTH || username.length() > USERNAME_MAX_LENGTH) {
                throw new ProfileValidationException(
                        "用户名长度需为 " + USERNAME_MIN_LENGTH + "–" + USERNAME_MAX_LENGTH + " 个字符");
            }
            if (!USERNAME_PATTERN.matcher(username).matches()) {
                throw new ProfileValidationException("用户名只能包含中英文、数字、下划线和连字符");
            }
        }
        if (fullName != null && fullName.length() > FULL_NAME_MAX_LENGTH) {
            throw new ProfileValidationException("姓名不能超过 " + FULL_NAME_MAX_LENGTH + " 个字符");
        }
        if (phone != null && !PHONE_PATTERN.matcher(phone).matches()) {
            throw new ProfileValidationException("请输入有效的手机号码");
        }
    }

    /** 空白视为清空，统一收敛成 null。 */
    private static String normalize(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
