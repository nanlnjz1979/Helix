package com.helix.quant.template;

import java.util.Arrays;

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

    public static TemplateStatus fromValue(String value) {
        return Arrays.stream(values())
                .filter(status -> status.value.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知模板状态: " + value));
    }
}
