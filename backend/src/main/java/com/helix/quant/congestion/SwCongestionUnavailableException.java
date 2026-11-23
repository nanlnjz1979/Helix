package com.helix.quant.congestion;

/** stockdata 拥挤度接口不可用或契约不符；映射为 503，不返回部分数据。 */
public class SwCongestionUnavailableException extends RuntimeException {
    public SwCongestionUnavailableException(String message) {
        super(message);
    }

    public SwCongestionUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
