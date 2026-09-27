package com.helix.quant.backtest;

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

@Service
public class BacktestQuoteService {
    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private final EntitlementQueryService entitlements;
    private final BacktestCatalogRepository catalog;

    public BacktestQuoteService(EntitlementQueryService entitlements) {
        this(entitlements, null);
    }

    @Autowired
    public BacktestQuoteService(EntitlementQueryService entitlements, BacktestCatalogRepository catalog) {
        this.entitlements = entitlements;
        this.catalog = catalog;
    }

    public BacktestQuote quote(String userId, CreateBacktestRequest request) {
        if (userId == null || userId.isBlank()) throw new BacktestValidationException("ownerId 不能为空");
        if (request == null || request.dateRange() == null
                || request.dateRange().start() == null || request.dateRange().end() == null
                || request.dateRange().end().isBefore(request.dateRange().start())) {
            throw new BacktestValidationException("dateRange 不合法");
        }
        validateStrategySource(request.strategyVersionId());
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

    private void validateStrategySource(String strategyVersionId) {
        if (catalog == null) return;
        StrategyVersionRecord strategyVersion = catalog.findStrategyVersion(strategyVersionId)
                .orElseThrow(() -> new BacktestValidationException("strategyVersionId 不存在或不可用"));
        String code = strategyVersion.code();
        if (code == null || code.isBlank()) {
            throw new BacktestValidationException("策略版本缺少源码，无法报价");
        }
        if (strategyVersion.codeHash() == null || !strategyVersion.codeHash().equals(sha256(code))) {
            throw new BacktestValidationException("策略源码 codeHash 与目录不一致");
        }
        if (!code.contains("initialize(") || !code.contains("handle_data(")) {
            throw new BacktestValidationException("策略源码必须提供 initialize 和 handle_data");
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
