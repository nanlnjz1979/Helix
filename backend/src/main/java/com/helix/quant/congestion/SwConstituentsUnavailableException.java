package com.helix.quant.congestion;

/** stockdata 成分股接口不可用或响应不符合契约。 */
public class SwConstituentsUnavailableException extends RuntimeException {
    public SwConstituentsUnavailableException(String message) {
        super(message);
    }

    public SwConstituentsUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
