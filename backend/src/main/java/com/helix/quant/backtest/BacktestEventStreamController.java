package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;

/**
 * 回测事件 SSE 流接口。
 *
 * <p>{@code GET /api/v1/backtests/{runId}/events}（{@code text/event-stream}）：先补发快照，
 * 再按 {@code Last-Event-ID} 增量补发历史事件后结束。当前实现为一次性回放而非长连接推送，
 * 超时 30 秒。需 BACKTEST_READ 权限。</p>
 */
@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestEventStreamController {
    private final BacktestEventQueryService query;
    private final boolean devUserHeaderEnabled;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final PermissionChecker permissions;

    @Autowired
    public BacktestEventStreamController(BacktestEventQueryService query,
                                         @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled,
                                         PermissionChecker permissions) {
        this.query = query;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
        this.permissions = permissions;
    }

    BacktestEventStreamController(BacktestEventQueryService query, boolean devUserHeaderEnabled) {
        this(query, devUserHeaderEnabled, (userId, permission) -> { });
    }

    /**
     * 建立 SSE 流并回放事件。
     *
     * @param lastEventId 客户端已收到的最后序号，用于断点续传；缺省从头开始
     * @return 一次性回放完毕的 {@link SseEmitter}
     */
    @GetMapping(value = "/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String runId,
                             @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        String ownerId = resolveOwner(headerOwner);
        permissions.requirePermission(ownerId, "BACKTEST_READ");
        BacktestEventReplay replay = query.replay(runId, ownerId, parseSequence(lastEventId));
        SseEmitter emitter = new SseEmitter(30_000L);
        try {
            send(emitter, "snapshot", null, new SnapshotPayload(replay.snapshot()));
            for (BacktestEvent event : replay.events()) send(emitter, event.type(), event.sequence(), event.payload());
            emitter.complete();
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
        return emitter;
    }

    private void send(SseEmitter emitter, String event, Long id, Object data) throws IOException {
        String json;
        try { json = objectMapper.writeValueAsString(data); }
        catch (JsonProcessingException e) { throw new IOException("SSE payload serialization failed", e); }
        var builder = SseEmitter.event().name(event).data(json);
        if (id != null) builder.id(Long.toString(id));
        emitter.send(builder);
    }

    private long parseSequence(String value) {
        if (value == null || value.isBlank()) return -1;
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new BacktestValidationException("Last-Event-ID 不合法"); }
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) return principal.userId();
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }

    private record SnapshotPayload(String runId, String status, int progress, String currentStage) {
        SnapshotPayload(BacktestRunSnapshot snapshot) {
            this(snapshot.runId(), snapshot.status().name().toLowerCase(java.util.Locale.ROOT), snapshot.progress(), snapshot.currentStage());
        }
    }
}
