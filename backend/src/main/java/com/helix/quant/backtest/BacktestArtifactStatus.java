package com.helix.quant.backtest;

public enum BacktestArtifactStatus {
    AVAILABLE("available"), GENERATING("generating"), FAILED("failed"), EXPIRED("expired"), REVOKED("revoked");

    private final String wireValue;

    BacktestArtifactStatus(String wireValue) { this.wireValue = wireValue; }

    public String wireValue() { return wireValue; }

    public static BacktestArtifactStatus fromWireValue(Object value) {
        if (value == null) throw new BacktestValidationException("artifact 状态缺失");
        for (BacktestArtifactStatus status : values()) {
            if (status.wireValue.equals(value.toString())) return status;
        }
        throw new BacktestValidationException("artifact 状态不合法");
    }
}
