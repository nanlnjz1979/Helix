package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 管理员批量积分调整的校验与编排。
 *
 * <p>负责入参规范化与约束校验：理由非空且不超过 500 字符、条目 1~100 条、同一批次不得重复用户、
 * 变化量非零且精度受限。创建幂等：命中既有 Idempotency-Key 时返回既有批次（replayed）。
 * 真正的余额校验、加锁与落账由 {@link PointsAdminAdjustmentRepository} 在同一事务内完成。</p>
 */
@Service
public class PointsAdminAdjustmentService {
    private final PointsAdminAdjustmentRepository repository;

    public PointsAdminAdjustmentService(PointsAdminAdjustmentRepository repository) {
        this.repository = repository;
    }

    /**
     * 校验入参并执行批量调整。
     *
     * <p>幂等：命中既有 Idempotency-Key 时直接返回既有批次，不重复调整。</p>
     */
    public PointsAdminAdjustmentBatch adjust(String actorId, String idempotencyKey,
                                             PointsAdminAdjustmentRequest request) {
        String actor = required(actorId, "操作者不能为空");
        String key = required(idempotencyKey, "Idempotency-Key 不能为空");
        if (key.length() > 160) throw new IllegalArgumentException("Idempotency-Key 不能超过 160 个字符");
        if (request == null) throw new IllegalArgumentException("请求不能为空");
        String reason = required(request.reason(), "调整理由不能为空");
        if (reason.length() > 500) throw new IllegalArgumentException("调整理由不能超过 500 个字符");
        List<PointsAdminAdjustmentItem> items = request.items();
        if (items == null || items.isEmpty() || items.size() > 100) {
            throw new IllegalArgumentException("积分调整条目必须为 1 至 100 条");
        }
        Set<String> userIds = new HashSet<>();
        // 逐条校验：非空、用户不重复、变化量非零且精度受限
        for (PointsAdminAdjustmentItem item : items) {
            if (item == null) throw new IllegalArgumentException("积分调整条目不能为空");
            String userId = required(item.userId(), "用户 ID 不能为空");
            if (!userIds.add(userId)) throw new IllegalArgumentException("同一批次不能重复调整同一用户");
            BigDecimal delta = item.delta();
            if (delta == null || delta.signum() == 0) throw new IllegalArgumentException("积分变化量不能为零");
            if (delta.scale() > 4 || delta.precision() > 20) {
                throw new IllegalArgumentException("积分变化量最多 4 位小数且总精度不能超过 20 位");
            }
        }
        Optional<PointsAdminAdjustmentBatch> existing = repository.findByIdempotency(key);
        if (existing.isPresent()) return existing.get().asReplay();
        return repository.adjust(actor, key, reason, items);
    }

    /** 最近的调整批次，供后台历史视图使用；limit 钳制在 1–100。 */
    public List<PointsAdminAdjustmentBatch> listRecent(int limit) {
        return repository.listRecent(Math.max(1, Math.min(limit, 100)));
    }

    /** 去空白并校验非空，否则抛出带指定提示的异常。 */
    private String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }
}
