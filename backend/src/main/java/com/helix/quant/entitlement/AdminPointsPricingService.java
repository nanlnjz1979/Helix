package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 计费规则草稿的校验与编排。
 *
 * <p>负责字段规范化（去空白、精度与范围校验）与创建幂等：先按 Idempotency-Key 查重，
 * 命中即返回既有版本（标记 replayed），保证重复提交不产生多份草稿。
 * 真正落库与审计由 {@link AdminPointsPricingRepository} 在同一事务内完成。</p>
 */
@Service
public class AdminPointsPricingService {
    private final AdminPointsPricingRepository repository;

    public AdminPointsPricingService(AdminPointsPricingRepository repository) {
        this.repository = repository;
    }

    /** 返回全部类别的计费规则概要（只读透传）。 */
    public List<AdminPointsPricingSummary> list() {
        return repository.findAll();
    }

    /** 校验类别 ID 后查询概要；类别 ID 为空即抛异常。 */
    public AdminPointsPricingSummary get(String categoryId) {
        String category = required(categoryId, "人员类别不能为空");
        return repository.find(category);
    }

    /**
     * 校验入参并创建计费规则草稿。
     *
     * <p>幂等：命中既有 Idempotency-Key 时直接返回既有版本（replayed=true），不重复落库。</p>
     */
    @Transactional
    public AdminPointsPricingVersion createDraft(String actorId, String categoryId, String idempotencyKey,
                                                  AdminPointsPricingRequest request) {
        required(actorId, "操作者不能为空");
        String category = required(categoryId, "人员类别不能为空");
        String key = required(idempotencyKey, "Idempotency-Key 不能为空");
        if (key.length() > 160) throw new AdminPointsPricingException("Idempotency-Key 不能超过 160 个字符");
        if (request == null) throw new AdminPointsPricingException("请求不能为空");
        String reason = required(request.reason(), "调整理由不能为空");
        if (reason.length() > 500) throw new AdminPointsPricingException("调整理由不能超过 500 个字符");

        AdminPointsPricingRule rule = validateRule(request);
        Optional<AdminPointsPricingVersion> existing = repository.findByIdempotency(category, key);
        if (existing.isPresent()) return existing.get().asReplay();
        return repository.createDraft(actorId, category, key, reason, rule);
    }

    /** 校验并归一化规则各字段：金额非负且精度受限，TTL 必须落在 1~86400 秒。 */
    private AdminPointsPricingRule validateRule(AdminPointsPricingRequest request) {
        BigDecimal base = nonNegative(request.basePoints(), "基础积分");
        BigDecimal perDay = nonNegative(request.perDateDayPoints(), "按日期计费积分");
        BigDecimal perMillion = nonNegative(request.perMillionCapitalPoints(), "按资金计费积分");
        BigDecimal minimum = nonNegative(request.minimumPoints(), "最低积分");
        Integer ttl = request.quoteTtlSeconds();
        if (ttl == null || ttl < 1 || ttl > 86400) {
            throw new AdminPointsPricingException("报价有效期必须为 1 至 86400 秒");
        }
        return new AdminPointsPricingRule(base, perDay, perMillion, minimum, ttl);
    }

    /** 要求非空且非负，并限制最多 4 位小数、总精度不超过 20 位；通过后统一保留 4 位小数。 */
    private BigDecimal nonNegative(BigDecimal value, String name) {
        if (value == null) throw new AdminPointsPricingException(name + "不能为空");
        if (value.signum() < 0) throw new AdminPointsPricingException(name + "不能为负数");
        if (value.scale() > 4 || value.precision() > 20) {
            throw new AdminPointsPricingException(name + "最多 4 位小数且总精度不能超过 20 位");
        }
        return value.setScale(4);
    }

    /** 去空白并校验非空，否则抛出带指定提示的异常。 */
    private String required(String value, String message) {
        if (value == null || value.isBlank()) throw new AdminPointsPricingException(message);
        return value.trim();
    }
}
