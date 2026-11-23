package com.helix.quant.congestion;

/**
 * stockdata 明确回答「该日期没有可用的行业/拥挤度数据」。
 *
 * <p>与「服务不可用」区分：404 是正常空态，页面应提示用户换一个日期或层级，
 * 而不是无限重试。</p>
 */
public class SwCandidatesNotFoundException extends RuntimeException {
    public SwCandidatesNotFoundException(String message) {
        super(message);
    }
}
