package com.helix.quant.simulator;

/**
 * 交易日历不可用或结果不可判定（stockdata 不可达、超时、非 2xx、契约不符、快照冲突、
 * 日期超出覆盖范围、命中工作日投影区、查询窗口内无已知开市日）。
 *
 * <p>由 {@link SimulatorExceptionHandler} 按 {@link #status()} 映射为 503 或读路径状态字段。</p>
 */
public class SimulatorTradingCalendarException extends RuntimeException {
    /** 读路径状态枚举：CALENDAR_UNAVAILABLE / OUT_OF_COVERAGE / PROJECTED / NO_OPEN_DAY。 */
    private final String status;

    public SimulatorTradingCalendarException(String message) {
        this(message, "CALENDAR_UNAVAILABLE", null);
    }

    public SimulatorTradingCalendarException(String message, Throwable cause) {
        this(message, "CALENDAR_UNAVAILABLE", cause);
    }

    public SimulatorTradingCalendarException(String message, String status) {
        this(message, status, null);
    }

    public SimulatorTradingCalendarException(String message, String status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /** 读路径应写入响应的状态枚举。 */
    public String status() {
        return status;
    }
}
