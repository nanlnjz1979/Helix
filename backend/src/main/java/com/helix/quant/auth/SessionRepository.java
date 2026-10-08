package com.helix.quant.auth;

import java.util.Optional;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 会话持久化端口。
 * findActiveByUserId 只返回未撤销且未过期的会话；revoke/revokeAllForUser 以撤销时间戳标记失效，
 * reason 记录撤销原因用于审计（如登出、改密、管理员操作）。
 */
public interface SessionRepository {
    /** 插入新会话。 */
    SessionRecord insert(SessionRecord session);
    /** 按会话 ID 查询。 */
    Optional<SessionRecord> findById(String id);
    /** 查询用户当前仍有效的会话（未撤销且未过期）。 */
    List<SessionRecord> findActiveByUserId(String userId, OffsetDateTime now);
    /** 查询会话所属用户。 */
    Optional<UserRecord> findUser(String userId);
    /** 撤销单个会话并记录原因。 */
    void revoke(String sessionId, String reason);
    /** 撤销某用户的全部有效会话并记录原因。 */
    void revokeAllForUser(String userId, String reason);
}
