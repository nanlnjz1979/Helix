package com.helix.quant.factor;

/** 网关提交/取消被拒时抛出；{@link #code()} 为错误码，会被落库到运行的 error_code。 */
public class FactorGatewaySubmissionException extends IllegalStateException {
    private final String code;

    public FactorGatewaySubmissionException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
