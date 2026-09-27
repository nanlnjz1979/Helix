package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
public class PointsAdminAdjustmentService {
    private final PointsAdminAdjustmentRepository repository;

    public PointsAdminAdjustmentService(PointsAdminAdjustmentRepository repository) {
        this.repository = repository;
    }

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

    private String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }
}
