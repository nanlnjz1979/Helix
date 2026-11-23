package com.helix.quant.congestion;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 申万行业拥挤度展示接口。
 *
 * <p>路径前缀 {@code /api/v1/congestion}：{@code GET} 返回一级/二级行业的
 * 拥挤度分位矩阵。需已登录（{@link AuthPrincipal}）。</p>
 *
 * <p>数据来自 stockdata 的只读接口，Helix 侧只做契约校验与转发，
 * 不在服务端重算指标，避免两处口径漂移。</p>
 */
@RestController
@RequestMapping("/api/v1/congestion")
public class SwCongestionController {
    private final SwCongestionService service;
    private final SwCycleService cycleService;
    private final SwConstituentsService constituentsService;
    private final SwConstituentDailyService constituentDailyService;
    private final SwCandidatesService candidatesService;

    public SwCongestionController(SwCongestionService service,
                                  SwCycleService cycleService,
                                  SwConstituentsService constituentsService,
                                  SwConstituentDailyService constituentDailyService,
                                  SwCandidatesService candidatesService) {
        this.service = service;
        this.cycleService = cycleService;
        this.constituentsService = constituentsService;
        this.constituentDailyService = constituentDailyService;
        this.candidatesService = candidatesService;
    }

    @GetMapping
    public SwCongestionMatrix query(Authentication authentication,
                                    @RequestParam(required = false) String level,
                                    @RequestParam(required = false) Integer days) {
        requirePrincipal(authentication);
        return service.query(level, days);
    }

    /**
     * 申万行业周期状态（拥挤度水平 × 价格方向）。
     *
     * <p>与 {@code GET /api/v1/congestion} 同前缀，是拥挤度的方向补充：
     * 拥挤度只说明资金热度，周期状态额外给出价格方向。</p>
     */
    @GetMapping("/cycle")
    public SwCycleSnapshot cycle(Authentication authentication,
                                 @RequestParam(required = false) String level,
                                 @RequestParam(required = false) Integer days) {
        requirePrincipal(authentication);
        return cycleService.query(level, days);
    }

    /**
     * 行业成分股行情（当日 / 5 日 / 20 日涨跌幅）。
     *
     * <p>用于点击热力图行业名后的右侧抽屉。行业和层级必须来自当前
     * 拥挤度矩阵，服务端仍会重新校验，避免把任意字符串转发给 stockdata。</p>
     */
    @GetMapping("/constituents")
    public SwConstituentsSnapshot constituents(Authentication authentication,
                                               @RequestParam(required = false) String level,
                                               @RequestParam(required = false) String industry,
                                               @RequestParam(required = false) String end) {
        requirePrincipal(authentication);
        return constituentsService.query(level, industry, end);
    }

    /**
     * 单只股票的日线序列（后复权 OHLC + 成交量 + 换手率）。
     *
     * <p>用于抽屉里点开某只成分股后画 K 线与量能。一次只展开一只，
     * 所以按需单取，不把全行业的时间序列塞进成分股列表响应。</p>
     */
    @GetMapping("/constituents/{code}/daily")
    public SwConstituentDaily constituentDaily(Authentication authentication,
                                                @PathVariable String code,
                                                @RequestParam(required = false) Integer days,
                                                @RequestParam(required = false) String end) {
        requirePrincipal(authentication);
        return constituentDailyService.query(code, days, end);
    }

    /**
     * 板块机会筛选：在潜力/顺势板块里按个股规则筛候选。
     *
     * <p>阈值与规则开关一并透传，保证页面显示的候选与「当时的筛选条件」
     * 可复现；Helix 不缓存口径，只缓存完整请求的响应。</p>
     */
    @GetMapping("/candidates")
    public SwCandidatesSnapshot candidates(Authentication authentication,
                                           @RequestParam(required = false) String level,
                                           @RequestParam(required = false) String date,
                                           @RequestParam(required = false) Double selfQuantileMax,
                                           @RequestParam(required = false) Double relStrengthMin,
                                           @RequestParam(required = false) Double singleDayShareMax,
                                           @RequestParam(required = false) Boolean enableNotCrowded,
                                           @RequestParam(required = false) Boolean enableModerateGain,
                                           @RequestParam(required = false) Boolean enableFundamental,
                                           @RequestParam(required = false) Boolean enableRelStrong) {
        requirePrincipal(authentication);
        return candidatesService.query(level, date, selfQuantileMax, relStrengthMin,
                singleDayShareMax, enableNotCrowded, enableModerateGain,
                enableFundamental, enableRelStrong);
    }

    /** 参数非法：400，并带上明确原因，不回显请求内容。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleInvalidArgument(
            IllegalArgumentException exception) {
        return org.springframework.http.ResponseEntity.badRequest().body(Map.of(
                "code", "INVALID_ARGUMENT",
                "message", String.valueOf(exception.getMessage())));
    }

    /** stockdata 不可用：503，不返回部分数据。 */
    @ExceptionHandler(SwCongestionUnavailableException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleUnavailable(
            SwCongestionUnavailableException exception) {
        return org.springframework.http.ResponseEntity.status(503).body(Map.of(
                "code", "SW_CONGESTION_UNAVAILABLE",
                "message", String.valueOf(exception.getMessage())));
    }

    /** 行业不存在或所选日期无行情：404，让抽屉显示明确空态。 */
    @ExceptionHandler(SwConstituentsNotFoundException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleConstituentsNotFound(
            SwConstituentsNotFoundException exception) {
        return org.springframework.http.ResponseEntity.status(404).body(Map.of(
                "code", "SW_CONSTITUENTS_NOT_FOUND",
                "message", String.valueOf(exception.getMessage())));
    }

    /** stockdata 成分股接口不可用：503，不返回部分成分股。 */
    @ExceptionHandler(SwConstituentsUnavailableException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleConstituentsUnavailable(
            SwConstituentsUnavailableException exception) {
        return org.springframework.http.ResponseEntity.status(503).body(Map.of(
                "code", "SW_CONSTITUENTS_UNAVAILABLE",
                "message", String.valueOf(exception.getMessage())));
    }

    /** 所选日期没有可用的候选数据：404，让页面显示空态而不是重试。 */
    @ExceptionHandler(SwCandidatesNotFoundException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleCandidatesNotFound(
            SwCandidatesNotFoundException exception) {
        return org.springframework.http.ResponseEntity.status(404).body(Map.of(
                "code", "SW_CANDIDATES_NOT_FOUND",
                "message", String.valueOf(exception.getMessage())));
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
