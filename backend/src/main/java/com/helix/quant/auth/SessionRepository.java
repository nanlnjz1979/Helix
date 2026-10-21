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
    /**
     * 撤销单个会话并记录原因。
     *
     * <p>返回是否真的撤销成功。刷新令牌轮换要靠这个返回值抢占：并发提交同一个 refresh token 时，
     * 只有第一个能撤销成功，第二个拿到 false 就应当被拒绝，否则一个令牌能换出两个会话。</p>
     */
    boolean revoke(String sessionId, String reason);
    /** 撤销某用户的全部有效会话并记录原因。 */
    void revokeAllForUser(String userId, String reason);
    /** 撤销某用户除指定会话外的全部有效会话：改密后让其他设备下线，当前设备保留。 */
    void revokeAllExcept(String userId, String sessionId, String reason);
    /**
     * 访问令牌的在线校验：会话未撤销、未过期，且用户仍为 active。
     *
     * <p>访问令牌本身只证明「签名有效、未过期」，不证明会话还在。登出、改密、管理员禁用账号之后，
     * 令牌如果不查这一下就还能用到过期。</p>
     */
    boolean isUsable(String sessionId, String userId);
}
