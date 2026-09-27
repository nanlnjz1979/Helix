package com.helix.quant.auth;

import java.util.Optional;
import java.time.OffsetDateTime;
import java.util.List;

public interface SessionRepository {
    SessionRecord insert(SessionRecord session);
    Optional<SessionRecord> findById(String id);
    List<SessionRecord> findActiveByUserId(String userId, OffsetDateTime now);
    Optional<UserRecord> findUser(String userId);
    void revoke(String sessionId, String reason);
    void revokeAllForUser(String userId, String reason);
}
