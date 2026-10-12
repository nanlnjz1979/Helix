package com.helix.quant.admin.policy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 管理策略的当前值读写与版本历史存储。 */
public interface AdminPolicyRepository {
    /** 读取当前生效值；行缺失时返回空表。 */
    Map<String, Object> loadCurrent(AdminPolicyKind kind);

    /** 覆盖当前生效值。 */
    void updateCurrent(AdminPolicyKind kind, Map<String, Object> payload, java.time.OffsetDateTime now);

    /** 按版本号倒序列出历史。 */
    List<AdminPolicyVersion> history(AdminPolicyKind kind);

    /** 取指定版本；不属于该种类时返回空。 */
    Optional<AdminPolicyVersion> findVersion(AdminPolicyKind kind, String versionId);

    /** 追加一条版本（版本号取当前最大值 +1）。 */
    AdminPolicyVersion append(AdminPolicyKind kind, Map<String, Object> payload, String createdBy,
                              String reason, java.time.OffsetDateTime now);
}
