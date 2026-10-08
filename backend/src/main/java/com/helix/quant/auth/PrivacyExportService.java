package com.helix.quant.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 隐私导出服务：生成用户个人数据快照（15 分钟有效）并记录审计；下载为一次性。
 * 快照仅含身份与安全元数据（账号、MFA 状态、会话、设备），不含口令哈希等敏感字段。
 */
@Service
public class PrivacyExportService {
    // 导出数据范围标识：身份与安全元数据 v1。
    static final String SCOPE = "identity_security_metadata_v1";
    private final PrivacyExportRepository repository;
    private final PrivacyExportDataSource dataSource;
    private final PrivacyExportAudit audit;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PrivacyExportService(PrivacyExportRepository repository, PrivacyExportDataSource dataSource,
                                PrivacyExportAudit audit, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.dataSource = dataSource;
        this.audit = audit;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public PrivacyExportResponse request(String userId, String currentSessionId) {
        requireUser(userId);
        OffsetDateTime now = now();
        String id = AuthTokenService.newId("pex_");
        OffsetDateTime expiresAt = now.plusMinutes(15);
        String payload = serialize(dataSource.load(userId, currentSessionId), now);
        PrivacyExport saved = repository.save(new PrivacyExport(id, userId, SCOPE, payload,
                expiresAt, null, now));
        audit.requested(userId, saved.id(), SCOPE);
        return new PrivacyExportResponse(saved.id(), saved.scope(), "ready", saved.expiresAt(),
                "/api/v1/privacy/export/" + saved.id());
    }

    @Transactional
    public PrivacyExportDownload download(String userId, String exportId) {
        requireUser(userId);
        if (exportId == null || exportId.isBlank()) throw new PrivacyExportNotFoundException();
        PrivacyExport export = repository.consumeForDownload(userId, exportId, now())
                .orElseThrow(PrivacyExportNotFoundException::new);
        return new PrivacyExportDownload(export.id(), export.payloadJson());
    }

    private String serialize(PrivacyExportData data, OffsetDateTime generatedAt) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", "identity-security-metadata-v1");
        root.put("scope", SCOPE);
        root.put("generatedAt", generatedAt);
        root.put("account", Map.of(
                "id", data.user().id(),
                "email", data.user().email(),
                "status", data.user().status(),
                "createdAt", data.user().createdAt()));
        Map<String, Object> mfa = new LinkedHashMap<>();
        mfa.put("enabled", data.mfa().enabled());
        mfa.put("enabledAt", data.mfa().enabledAt());
        root.put("mfa", mfa);
        root.put("sessions", data.sessions());
        root.put("devices", data.devices());
        try {
            return objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("隐私导出内容生成失败", exception);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private void requireUser(String userId) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
    }
}
