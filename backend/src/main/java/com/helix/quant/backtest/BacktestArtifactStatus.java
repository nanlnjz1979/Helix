package com.helix.quant.backtest;

/**
 * 产物生命周期状态。
 *
 * <p>{@code wireValue} 为线上字符串，与执行侧/前端约定一一对应。取值：
 * {@code available} 可下载；{@code generating} 生成中；{@code failed} 生成失败；
 * {@code expired} 已过期；{@code revoked} 已撤销。其中 expired/revoked 为不可下载的终态。</p>
 */
public enum BacktestArtifactStatus {
    AVAILABLE("available"), GENERATING("generating"), FAILED("failed"), EXPIRED("expired"), REVOKED("revoked");

    private final String wireValue;

    BacktestArtifactStatus(String wireValue) { this.wireValue = wireValue; }

    public String wireValue() { return wireValue; }

    /** 由线上字符串解析状态；null 或未知值抛 {@link BacktestValidationException}。 */
    public static BacktestArtifactStatus fromWireValue(Object value) {
        if (value == null) throw new BacktestValidationException("artifact 状态缺失");
        for (BacktestArtifactStatus status : values()) {
            if (status.wireValue.equals(value.toString())) return status;
        }
        throw new BacktestValidationException("artifact 状态不合法");
    }
}
