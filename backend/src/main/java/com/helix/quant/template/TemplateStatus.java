package com.helix.quant.template;

import java.util.Arrays;

/**
 * 模板版本状态机。
 *
 * <p>流转：{@code DRAFT} →（提交）→ {@code REVIEWING} →（通过）→ {@code PUBLISHED} /（驳回）→ {@code REJECTED}；
 * {@code PUBLISHED} →（下线）→ {@code OFFLINE}。{@code value} 为落库/对外传输的字符串形式。</p>
 */
public enum TemplateStatus {
    DRAFT("draft"),
    REVIEWING("reviewing"),
    PUBLISHED("published"),
    REJECTED("rejected"),
    OFFLINE("offline");

    private final String value;

    TemplateStatus(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    /** 由落库字符串反查枚举；未知值抛 {@link IllegalArgumentException}。 */
    public static TemplateStatus fromValue(String value) {
        return Arrays.stream(values())
                .filter(status -> status.value.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知模板状态: " + value));
    }
}
