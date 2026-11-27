package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.EntitlementQueryService;
import com.helix.quant.entitlement.EntitlementSummary;
import com.helix.quant.entitlement.PointsAccountSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 回测报价服务。
 *
 * <p>按授权（entitlement）中的计价参数计算预估积分：基础费 + 按日费用 × 天数 +
 * 按百万本金费用 × 本金（百万）后取下限，保留 4 位小数。同时校验策略版本存在、未删除、
 * 源码哈希一致，且源码形态与请求的 strategyEntryPoint 一致。</p>
 */
@Service
public class BacktestQuoteService {
    // 计价按「每百万本金」为单位，故需除以该常量
    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private static final String CALLBACK_ENTRY_POINT = "qwesdk_callback_v1";
    private static final String SCRIPT_ENTRY_POINT = "qwesdk_script";
    private static final Set<String> SCRIPT_ENTRY_POINT_ALIASES = Set.of("qwesdk_script_v1", "qwesdk_script_v2");
    private static final Set<String> SUPPORTED_ENTRY_POINTS = Set.of(CALLBACK_ENTRY_POINT, SCRIPT_ENTRY_POINT);
    private final EntitlementQueryService entitlements;
    private final BacktestCatalogRepository catalog;
    private final DatasetExecutionAdmission datasetAdmission;
    private final BacktestQuotaService quotaService;

    public BacktestQuoteService(EntitlementQueryService entitlements) {
        this(entitlements, null, null, new ObjectMapper(), null);
    }

    public BacktestQuoteService(EntitlementQueryService entitlements, BacktestCatalogRepository catalog) {
        this(entitlements, catalog, null, new ObjectMapper(), null);
    }

    BacktestQuoteService(EntitlementQueryService entitlements, BacktestQuotaService quotaService) {
        this(entitlements, null, null, new ObjectMapper(), quotaService);
    }

    @Autowired
    public BacktestQuoteService(EntitlementQueryService entitlements,
                                BacktestCatalogRepository catalog,
                                DatasetAuthorizationChecker datasetAuthorizations,
                                ObjectMapper objectMapper,
                                BacktestQuotaService quotaService) {
        this.entitlements = entitlements;
        this.catalog = catalog;
        this.quotaService = quotaService;
        this.datasetAdmission = catalog == null
                ? null : new DatasetExecutionAdmission(catalog, datasetAuthorizations, objectMapper);
    }

    /**
     * 计算回测报价。
     *
     * @param userId 归属主体
     * @param request 回测请求（用于取日期区间与初始资金）
     * @return 报价（含计价快照与账户余额）
     * @throws BacktestValidationException 主体缺失、dateRange 非法或策略版本不可用
     */
    public BacktestQuote quote(String userId, CreateBacktestRequest request) {
        validateQuoteInput(userId, request);
        StrategyVersionRecord strategyVersion = validateStrategySource(
                request.strategyVersionId(), request.strategyEntryPoint());
        validateStrategyVersionAccess(userId, strategyVersion);
        if (datasetAdmission != null) {
            datasetAdmission.requireExecutable(userId, request, strategyVersion);
        }
        if (quotaService != null) {
            quotaService.requireAvailable(userId);
        }
        return calculateQuote(userId, request);
    }

    /**
     * Calculates pricing after the create-run use case has completed strategy and
     * dataset admission. This avoids a second, independently timed latest-ready
     * selection while preserving request validation and the points-account check.
     */
    public BacktestQuote quoteAfterAdmission(String userId, CreateBacktestRequest request) {
        validateQuoteInput(userId, request);
        return calculateQuote(userId, request);
    }

    private void validateQuoteInput(String userId, CreateBacktestRequest request) {
        if (userId == null || userId.isBlank()) throw new BacktestValidationException("ownerId 不能为空");
        if (request == null || request.dateRange() == null
                || request.dateRange().start() == null || request.dateRange().end() == null
                || request.dateRange().end().isBefore(request.dateRange().start())) {
            throw new BacktestValidationException("dateRange 不合法");
        }
    }

    private BacktestQuote calculateQuote(String userId, CreateBacktestRequest request) {
        EntitlementSummary effective = entitlements.getEntitlements(userId);
        Map<String, Object> pricing = effective == null || effective.pricing() == null
                ? Map.of() : effective.pricing();
        long days = ChronoUnit.DAYS.between(request.dateRange().start(), request.dateRange().end()) + 1;
        BigDecimal capital = request.initialCapital() == null ? BigDecimal.ZERO : request.initialCapital();
        BigDecimal base = nonNegativeNumber(pricing.get("basePoints"));
        BigDecimal perDay = nonNegativeNumber(pricing.get("perDateDayPoints"));
        BigDecimal perMillion = nonNegativeNumber(pricing.get("perMillionCapitalPoints"));
        BigDecimal minimum = nonNegativeNumber(pricing.get("minimumPoints"));
        BigDecimal computed = base.add(perDay.multiply(BigDecimal.valueOf(days)))
                .add(perMillion.multiply(capital.max(BigDecimal.ZERO)).divide(MILLION, 8, RoundingMode.HALF_UP));
        BigDecimal quoted = computed.max(minimum).setScale(4, RoundingMode.HALF_UP);
        int ttl = positiveInt(pricing.get("quoteTtlSeconds"), 300);
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        PointsAccountSummary account = entitlements.getPointsAccount(userId);
        BigDecimal available = account == null || account.availableBalance() == null
                ? BigDecimal.ZERO : account.availableBalance();
        BigDecimal held = account == null || account.heldBalance() == null
                ? BigDecimal.ZERO : account.heldBalance();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("basePoints", base);
        snapshot.put("perDateDayPoints", perDay);
        snapshot.put("perMillionCapitalPoints", perMillion);
        snapshot.put("minimumPoints", minimum);
        snapshot.put("inclusiveDateDays", days);
        snapshot.put("initialCapital", capital);
        snapshot.put("quoteTtlSeconds", ttl);
        return new BacktestQuote(quoted, available, held, effective == null ? 0 : effective.policyVersion(),
                createdAt, createdAt.plusSeconds(ttl), Map.copyOf(snapshot),
                effective == null || effective.limits() == null ? Map.of() : effective.limits());
    }

    private BigDecimal nonNegativeNumber(Object value) {
        try {
            BigDecimal parsed = value instanceof BigDecimal decimal ? decimal
                    : new BigDecimal(String.valueOf(value));
            return parsed.signum() < 0 ? BigDecimal.ZERO : parsed;
        } catch (RuntimeException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private int positiveInt(Object value, int fallback) {
        try {
            int parsed = value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
            return parsed > 0 ? parsed : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    /** 校验策略版本存在、未删除、源码哈希一致，且入口与源码形态匹配；未装配目录时跳过。 */
    private StrategyVersionRecord validateStrategySource(String strategyVersionId, String requestedEntryPoint) {
        if (catalog == null) return null;
        StrategyVersionRecord strategyVersion = catalog.findStrategyVersion(strategyVersionId)
                .orElseThrow(() -> new BacktestValidationException("strategyVersionId 不存在或不可用"));
        if (strategyVersion.strategyDeleted()) {
            throw new BacktestValidationException("策略已删除，无法发起回测");
        }
        String code = strategyVersion.code();
        if (code == null || code.isBlank()) {
            throw new BacktestValidationException("策略版本缺少源码，无法报价");
        }
        if (strategyVersion.codeHash() == null || !strategyVersion.codeHash().equals(sha256(code))) {
            throw new BacktestValidationException("策略源码 codeHash 与目录不一致");
        }
        // 报价与实际运行必须使用同一入口语义：历史脚本别名归一后按 main(runtime) 校验，
        // 回调入口仍按 initialize/handle_data 校验，否则纯脚本策略会在报价阶段被误拒。
        String entryPoint = normalizeEntryPoint(requestedEntryPoint);
        if (SCRIPT_ENTRY_POINT.equals(entryPoint)) {
            if (!code.contains("main(") || !code.contains("runtime")) {
                throw new BacktestValidationException("脚本策略源码必须提供 main(runtime)");
            }
        } else if (!code.contains("initialize(") || !code.contains("handle_data(")) {
            throw new BacktestValidationException("策略源码必须提供 initialize 和 handle_data");
        }
        return strategyVersion;
    }

    private String normalizeEntryPoint(String value) {
        String normalized = value == null || value.isBlank() ? CALLBACK_ENTRY_POINT : value.trim();
        if (SCRIPT_ENTRY_POINT_ALIASES.contains(normalized)) return SCRIPT_ENTRY_POINT;
        if (!SUPPORTED_ENTRY_POINTS.contains(normalized)) {
            throw new BacktestValidationException("strategyEntryPoint 不受支持");
        }
        return normalized;
    }

    /**
     * 报价与正式 Run 共用相同的策略准入语义。草稿只允许归属人使用，避免未授权主体
     * 通过 Quote 探测他人草稿的数据集、市场与覆盖范围准入结果。
     */
    private void validateStrategyVersionAccess(String ownerId, StrategyVersionRecord strategyVersion) {
        if (strategyVersion == null) return;
        if (strategyVersion.strategyDeleted()) {
            throw new BacktestValidationException("策略已删除，无法发起回测");
        }
        if ("archived".equals(strategyVersion.status())) {
            throw new BacktestValidationException("策略版本已归档，不能发起回测");
        }
        if ("draft".equals(strategyVersion.status()) && !ownerId.equals(strategyVersion.ownerId())) {
            throw new BacktestValidationException("策略版本只能回测自己创建的草稿");
        }
        if (!"draft".equals(strategyVersion.status()) && !"published".equals(strategyVersion.status())) {
            throw new BacktestValidationException("策略版本状态不可用于回测");
        }
    }

    private String sha256(String value) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("策略源码摘要计算失败", exception);
        }
    }
}
