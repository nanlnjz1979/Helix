package com.helix.quant.admin.policy;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理策略的读写与版本化。
 *
 * <p>「保存」与「回滚」都是同一个动作：校验 → 覆盖当前生效值 → 追加一条新版本，整体在一个事务里。
 * 回滚**不删旧版本、不改指针**，而是把历史版本重新应用一遍并记成新版本，这样历史始终是追加式的，
 * 能看出「谁在什么时候退回到了哪一版」。这也是复用而非新增一条回滚链路的原因。</p>
 */
@Service
public class AdminPolicyService {
    /** 数值字段上限：只是拦住明显荒谬的输入（如 10 亿天），不表达业务约束。 */
    private static final int MAX_INTEGER_VALUE = 100_000;
    private static final int MAX_OWNER_TEAM_LENGTH = 120;
    private static final int MAX_OWNER_CONTACT_LENGTH = 240;
    private static final int MAX_REASON_LENGTH = 500;

    private final AdminPolicyRepository repository;
    private final Clock clock;

    public AdminPolicyService(AdminPolicyRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 当前值与历史。 */
    public AdminPolicySnapshot get(AdminPolicyKind kind) {
        return new AdminPolicySnapshot(repository.loadCurrent(kind), repository.history(kind));
    }

    /** 保存一组新值：覆盖当前生效值并追加一条版本。 */
    @Transactional
    public AdminPolicyVersion save(AdminPolicyKind kind, Map<String, Object> payload, String actorId, String reason) {
        Map<String, Object> normalized = validate(kind, payload);
        OffsetDateTime now = OffsetDateTime.now(clock);
        repository.updateCurrent(kind, normalized, now);
        return repository.append(kind, normalized, actorId, trimmed(reason), now);
    }

    /** 以历史版本新建一版（回滚）。 */
    @Transactional
    public AdminPolicyVersion applyVersion(AdminPolicyKind kind, String versionId, String actorId, String reason) {
        AdminPolicyVersion source = repository.findVersion(kind, versionId)
                .orElseThrow(() -> new AdminPolicyNotFoundException(versionId));
        Map<String, Object> normalized = validate(kind, source.payload());
        OffsetDateTime now = OffsetDateTime.now(clock);
        repository.updateCurrent(kind, normalized, now);
        String note = trimmed(reason);
        if (note == null) {
            note = "回滚到 v" + source.versionNo();
        }
        return repository.append(kind, normalized, actorId, note, now);
    }

    /**
     * 校验并归一化策略值。
     *
     * <p>归一化而不是只校验：返回的 map 一定包含全部字段（数值转成 int、文本去掉首尾空白），
     * 这样写进版本快照的形状永远一致，前端回填时不必再判空。</p>
     */
    private Map<String, Object> validate(AdminPolicyKind kind, Map<String, Object> payload) {
        Map<String, Object> source = payload == null ? Map.of() : payload;
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (String field : kind.positiveIntegerFields()) {
            normalized.put(field, requirePositiveInteger(kind, field, source.get(field)));
        }
        normalized.put("ownerTeam", requireText("负责人团队", source.get("ownerTeam"), MAX_OWNER_TEAM_LENGTH, true));
        normalized.put("ownerContact", requireText("联系方式", source.get("ownerContact"), MAX_OWNER_CONTACT_LENGTH, false));
        return normalized;
    }

    private int requirePositiveInteger(AdminPolicyKind kind, String field, Object value) {
        if (value == null || (value instanceof String text && text.isBlank())) {
            throw new AdminPolicyValidationException(field + " 不能为空");
        }
        int parsed;
        try {
            parsed = value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            throw new AdminPolicyValidationException(field + " 必须是整数");
        }
        if (parsed <= 0) {
            throw new AdminPolicyValidationException(field + " 必须大于 0");
        }
        if (parsed > MAX_INTEGER_VALUE) {
            throw new AdminPolicyValidationException(field + " 不能大于 " + MAX_INTEGER_VALUE);
        }
        return parsed;
    }

    private String requireText(String label, Object value, int maxLength, boolean required) {
        String text = value == null ? "" : String.valueOf(value).trim();
        if (text.isEmpty()) {
            if (required) {
                throw new AdminPolicyValidationException(label + " 不能为空");
            }
            return null;
        }
        if (text.length() > maxLength) {
            throw new AdminPolicyValidationException(label + " 不能超过 " + maxLength + " 个字符");
        }
        return text;
    }

    private String trimmed(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String text = reason.trim();
        if (text.length() > MAX_REASON_LENGTH) {
            throw new AdminPolicyValidationException("修改原因不能超过 " + MAX_REASON_LENGTH + " 个字符");
        }
        return text;
    }
}
