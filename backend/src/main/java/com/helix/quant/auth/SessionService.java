package com.helix.quant.auth;

import com.helix.quant.entitlement.PermissionDeniedException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class SessionService {
    private final SessionRepository sessions;

    public SessionService(SessionRepository sessions) {
        this.sessions = sessions;
    }

    public void revoke(String userId, String sessionId) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
        if (sessionId == null || sessionId.isBlank()) throw new SessionNotFoundException(sessionId);
        SessionRecord session = sessions.findById(sessionId)
                .orElseThrow(() -> new SessionNotFoundException(sessionId));
        if (!userId.equals(session.userId())) {
            throw new PermissionDeniedException("SESSION_REVOKE");
        }
        sessions.revoke(sessionId, "user_revoked");
    }

    public List<SessionSummary> list(String userId, String currentSessionId) {
        requireUser(userId);
        return sessions.findActiveByUserId(userId, OffsetDateTime.now(ZoneOffset.UTC)).stream()
                .map(session -> new SessionSummary(session.id(), session.id().equals(currentSessionId),
                        session.createdAt(), session.expiresAt()))
                .toList();
    }

    public void revokeAll(String userId) {
        requireUser(userId);
        sessions.revokeAllForUser(userId, "user_revoked_all");
    }

    private void requireUser(String userId) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
    }
}
