package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.strategy.PageInfo;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Objects;

/**
 * {@link BacktestRunRepository} 的 JDBC 实现，操作 {@code backtest_runs} 表。
 *
 * <p>列表查询联表目录（strategies/dataset_versions）与结果表补充策略名、数据集名与收益指标，
 * 以 (created_at, run_id) 复合游标倒序分页。状态推进均为条件更新（见各方法 SQL 的 status 约束），
 * 返回是否发生迁移以支持并发下的乐观控制；落库状态字符串为小写。
 */
@Repository
public class JdbcBacktestRunRepository implements BacktestRunRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcBacktestRunRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public BacktestRunPage findPage(String ownerId, String status, String cursor, int pageSize) {
        Cursor decoded = cursor == null ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT r.run_id, r.owner_id, r.strategy_version_id, r.status, r.progress, r.current_stage, "
                        + "r.idempotency_key, r.request_json, r.created_at, r.quoted_points, r.held_points, "
                        + "r.pricing_policy_version, r.quote_expires_at, r.parent_run_id, r.retry_no, r.error_code, "
                        + "s.name AS catalog_strategy_name, (s.deleted_at IS NOT NULL) AS catalog_strategy_deleted, "
                        + "dv.display_name AS catalog_dataset_name, "
                        + "(br.summary_json ->> 'totalReturn')::double precision AS total_return, "
                        + "(br.summary_json ->> 'maxDrawdown')::double precision AS max_drawdown, "
                        + "pa.available_balance AS current_available_points, "
                        + "pa.held_balance AS current_held_points "
                        + "FROM backtest_runs r "
                        + "LEFT JOIN strategy_versions sv ON sv.id = r.strategy_version_id "
                        + "LEFT JOIN strategies s ON s.id = sv.strategy_id AND s.owner_id = r.owner_id "
                        + "LEFT JOIN dataset_versions dv ON dv.id = r.request_json #>> '{dataset,id}' "
                        + "AND dv.version = r.request_json #>> '{dataset,version}' "
                        + "LEFT JOIN backtest_results br ON br.run_id = r.run_id AND br.status = 'succeeded' "
                        + "LEFT JOIN points_settlements ps ON ps.run_id = r.run_id "
                        + "LEFT JOIN points_accounts pa ON pa.id = ps.account_id "
                        + "WHERE r.owner_id = ?");
        List<Object> args = new ArrayList<>(List.of(ownerId));
        if (status != null) {
            sql.append(" AND r.status = ?");
            args.add(status);
        }
        if (decoded != null) {
            sql.append(" AND (r.created_at, r.run_id) < (?, ?)");
            args.add(decoded.createdAt());
            args.add(decoded.runId());
        }
        sql.append(" ORDER BY r.created_at DESC, r.run_id DESC LIMIT ?");
        args.add(pageSize + 1);

        List<BacktestRunResponse> rows = jdbc.query(sql.toString(), this::mapListItem, args.toArray());
        boolean hasNext = rows.size() > pageSize;
        List<BacktestRunResponse> items = hasNext ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasNext ? Cursor.encode(items.get(items.size() - 1)) : null;
        return new BacktestRunPage(items, new PageInfo(nextCursor, hasNext, pageSize, items.size()));
    }

    @Override
    public Optional<BacktestRunSnapshot> findById(String runId) {
        return jdbc.query(
                "SELECT run_id, owner_id, strategy_version_id, status, progress, current_stage, "
                        + "idempotency_key, request_json, created_at, quoted_points, held_points, pricing_policy_version, quote_expires_at, parent_run_id, retry_no, error_code FROM backtest_runs WHERE run_id = ?",
                this::mapOne, runId).stream().findFirst();
    }

    @Override
    public Optional<BacktestRunSnapshot> findByIdForUpdate(String runId) {
        return jdbc.query(
                "SELECT run_id, owner_id, strategy_version_id, status, progress, current_stage, "
                        + "idempotency_key, request_json, created_at, quoted_points, held_points, pricing_policy_version, quote_expires_at, parent_run_id, retry_no, error_code "
                        + "FROM backtest_runs WHERE run_id = ? FOR UPDATE",
                this::mapOne, runId).stream().findFirst();
    }

    @Override
    public List<BacktestWatchdogCandidate> findWatchdogCandidates(OffsetDateTime activeBefore, int limit) {
        return jdbc.query("""
                        SELECT r.run_id, r.status, r.request_json,
                               GREATEST(r.created_at, r.queued_at, e.last_activity_at) AS last_activity_at,
                               COALESCE(e.execution_started_at, r.queued_at, r.created_at) AS execution_started_at
                        FROM backtest_runs r
                        LEFT JOIN LATERAL (
                            SELECT MAX(occurred_at) AS last_activity_at,
                                   MIN(occurred_at) FILTER (WHERE event_type IN ('running', 'persisting')) AS execution_started_at
                            FROM backtest_events WHERE run_id = r.run_id
                        ) e ON TRUE
                        WHERE (
                            (r.status IN ('queued', 'cancelling')
                                AND GREATEST(r.created_at, r.queued_at, e.last_activity_at) < ?)
                            OR
                            (r.status IN ('running', 'persisting')
                                AND COALESCE(e.execution_started_at, r.queued_at, r.created_at) < ?)
                        )
                        ORDER BY COALESCE(e.execution_started_at, r.queued_at, r.created_at), r.run_id
                        LIMIT ?
                        """, (rs, rowNum) -> {
                    Map<String, Object> request = readJson(rs.getString("request_json"));
                    return new BacktestWatchdogCandidate(rs.getString("run_id"),
                            BacktestRunStatus.valueOf(rs.getString("status").toUpperCase()),
                            rs.getObject("last_activity_at", OffsetDateTime.class),
                            rs.getObject("execution_started_at", OffsetDateTime.class),
                            wallSeconds(request));
                }, activeBefore, activeBefore, limit);
    }

    @Override
    public Optional<BacktestWatchdogContext> findWatchdogContextForUpdate(String runId) {
        Optional<BacktestRunSnapshot> locked = findByIdForUpdate(runId);
        if (locked.isEmpty()) return Optional.empty();
        BacktestRunSnapshot run = locked.get();
        TimeContext time = jdbc.query("""
                        SELECT GREATEST(r.created_at, r.queued_at, MAX(e.occurred_at)) AS last_activity_at,
                               COALESCE(MIN(e.occurred_at) FILTER (WHERE e.event_type IN ('running', 'persisting')),
                                        r.queued_at, r.created_at) AS execution_started_at
                        FROM backtest_runs r
                        LEFT JOIN backtest_events e ON e.run_id = r.run_id
                        WHERE r.run_id = ?
                        GROUP BY r.run_id
                        """, (rs, rowNum) -> new TimeContext(
                        rs.getObject("last_activity_at", OffsetDateTime.class),
                        rs.getObject("execution_started_at", OffsetDateTime.class)), runId).stream().findFirst()
                .orElse(new TimeContext(run.createdAt(), run.createdAt()));
        return Optional.of(new BacktestWatchdogContext(run, time.lastActivityAt(),
                time.executionStartedAt(), wallSeconds(run.requestSnapshot())));
    }

    @Override
    public boolean markWatchdogTerminal(String runId, BacktestRunStatus expected,
                                        BacktestRunStatus next, int progress, String stage,
                                        String errorCode) {
        return jdbc.update("UPDATE backtest_runs SET status = ?, progress = ?, current_stage = ?, error_code = ? "
                        + "WHERE run_id = ? AND status = ? AND status IN ('queued', 'running', 'persisting', 'cancelling')",
                next.name().toLowerCase(), progress, stage, errorCode, runId,
                expected.name().toLowerCase()) == 1;
    }

    @Override
    public Optional<BacktestRunSnapshot> findByIdempotencyKey(String ownerId, String idempotencyKey) {
        return jdbc.query(
                "SELECT run_id, owner_id, strategy_version_id, status, progress, current_stage, "
                        + "idempotency_key, request_json, created_at, quoted_points, held_points, pricing_policy_version, quote_expires_at, parent_run_id, retry_no, error_code FROM backtest_runs "
                        + "WHERE owner_id = ? AND idempotency_key = ?",
                this::mapOne, ownerId, idempotencyKey).stream().findFirst();
    }

    @Override
    public Optional<BacktestRunSnapshot> findByIdForOwner(String runId, String ownerId) {
        return jdbc.query(
                "SELECT run_id, owner_id, strategy_version_id, status, progress, current_stage, "
                        + "idempotency_key, request_json, created_at, quoted_points, held_points, pricing_policy_version, quote_expires_at, parent_run_id, retry_no, error_code FROM backtest_runs "
                        + "WHERE run_id = ? AND owner_id = ?",
                this::mapOne, runId, ownerId).stream().findFirst();
    }

    @Override
    public Optional<BacktestRunResponse> findDetailByIdForOwner(String runId, String ownerId) {
        return jdbc.query(
                "SELECT r.run_id, r.owner_id, r.strategy_version_id, r.status, r.progress, r.current_stage, "
                        + "r.idempotency_key, r.request_json, r.created_at, r.quoted_points, r.held_points, "
                        + "r.pricing_policy_version, r.quote_expires_at, r.parent_run_id, r.retry_no, r.error_code, "
                        + "s.name AS catalog_strategy_name, (s.deleted_at IS NOT NULL) AS catalog_strategy_deleted, "
                        + "dv.display_name AS catalog_dataset_name, "
                        + "(br.summary_json ->> 'totalReturn')::double precision AS total_return, "
                        + "(br.summary_json ->> 'maxDrawdown')::double precision AS max_drawdown, "
                        + "pa.available_balance AS current_available_points, "
                        + "pa.held_balance AS current_held_points "
                        + "FROM backtest_runs r "
                        + "LEFT JOIN strategy_versions sv ON sv.id = r.strategy_version_id "
                        + "LEFT JOIN strategies s ON s.id = sv.strategy_id AND s.owner_id = r.owner_id "
                        + "LEFT JOIN dataset_versions dv ON dv.id = r.request_json #>> '{dataset,id}' "
                        + "AND dv.version = r.request_json #>> '{dataset,version}' "
                        + "LEFT JOIN backtest_results br ON br.run_id = r.run_id AND br.status = 'succeeded' "
                        + "LEFT JOIN points_settlements ps ON ps.run_id = r.run_id "
                        + "LEFT JOIN points_accounts pa ON pa.id = ps.account_id "
                        + "WHERE r.run_id = ? AND r.owner_id = ?",
                this::mapDetail, runId, ownerId).stream().findFirst();
    }

    /** 统计排在本运行之前（同序按 created_at, run_id）的 queued/submitting 运行数，用于展示排队位次。 */
    @Override
    public int countQueuedAhead(OffsetDateTime createdAt, String runId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM backtest_runs WHERE status IN ('queued', 'submitting') "
                        + "AND (created_at, run_id) < (?, ?)",
                Integer.class, createdAt, runId);
        return count == null ? 0 : count;
    }

    @Override
    public BacktestRunSnapshot insert(BacktestRunSnapshot snapshot) {
        try {
            jdbc.update(
                    "INSERT INTO backtest_runs "
                            + "(run_id, owner_id, strategy_version_id, status, progress, current_stage, "
                            + "idempotency_key, request_json, created_at, quoted_points, held_points, pricing_policy_version, quote_expires_at, parent_run_id, retry_no) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?)",
                    snapshot.runId(), snapshot.ownerId(), snapshot.strategyVersionId(),
                    snapshot.status().name().toLowerCase(), snapshot.progress(), snapshot.currentStage(),
                    snapshot.idempotencyKey(), writeJson(snapshot.requestSnapshot()), snapshot.createdAt(),
                    snapshot.quotedPoints(), snapshot.heldPoints(), snapshot.pricingPolicyVersion(), snapshot.quoteExpiresAt(),
                    snapshot.parentRunId(), snapshot.retryNo());
            return snapshot;
        } catch (org.springframework.dao.DuplicateKeyException exception) {
            throw new DuplicateKeyException("回测幂等键已存在", exception);
        }
    }

    @Override
    public void recordErrorCode(String runId, String errorCode) {
        jdbc.update("UPDATE backtest_runs SET error_code = ? WHERE run_id = ?", errorCode, runId);
    }

    @Override
    public boolean updateStatus(String runId, BacktestRunStatus expected, BacktestRunStatus status,
                                int progress, String currentStage) {
        // fromStatus 谓词不能省：状态库是共享的，两个回调可以同时读到 RUNNING，
        // 一个写 FAILED、一个写 RUNNING，谁后写谁生效——结果取决于提交顺序而不是事实。
        return jdbc.update("UPDATE backtest_runs SET status = ?, progress = ?, current_stage = ? "
                        + "WHERE run_id = ? AND status = ?",
                status.name().toLowerCase(), progress, currentStage, runId,
                expected.name().toLowerCase()) == 1;
    }

    @Override
    public boolean markSubmissionFailed(String runId) {
        return jdbc.update("UPDATE backtest_runs SET status = 'failed', progress = 100, current_stage = 'submission_failed' "
                        + "WHERE run_id = ? AND status IN ('created', 'submitting', 'cancelling')", runId) == 1;
    }

    @Override
    public void noteActiveStage(String runId, String stage) {
        jdbc.update("UPDATE backtest_runs SET current_stage = ? WHERE run_id = ? AND status IN ('created', 'submitting')",
                stage, runId);
    }

    /**
     * 记录网关受理结果并推进状态：created/submitting/queued → queued；cancelling 保持 cancelling
     * 仅补关联信息。queued 分支用于同一 Run 的 Outbox 重放，不改变请求快照或积分。
     * 条件更新未命中时回查确认是否已由并发写入相同关联（幂等），否则抛异常。
     */
    @Override
    public void markQueued(String runId, ExecutionGatewaySubmission submission) {
        int updated = jdbc.update("UPDATE backtest_runs SET status = CASE WHEN status IN ('created', 'submitting', 'queued') "
                        + "THEN 'queued' ELSE status END, current_stage = CASE WHEN status IN ('created', 'submitting', 'queued') "
                        + "THEN 'queued' ELSE 'cancellation_requested' END, "
                        + "gateway_request_id = ?, celery_task_id = ?, queue_name = ?, queued_at = CURRENT_TIMESTAMP "
                        + "WHERE run_id = ? AND status IN ('created', 'submitting', 'queued', 'cancelling')",
                submission.gatewayRequestId(), submission.celeryTaskId(), submission.queueName(), runId);
        if (updated != 1) {
            List<RunCorrelation> existing = jdbc.query(
                    "SELECT status, gateway_request_id, celery_task_id FROM backtest_runs WHERE run_id = ?",
                    (rs, rowNum) -> new RunCorrelation(rs.getString("status"),
                            rs.getString("gateway_request_id"), rs.getString("celery_task_id")), runId);
            if (existing.stream().anyMatch(value -> ("queued".equals(value.status()) || "cancelling".equals(value.status()))
                    && Objects.equals(value.gatewayRequestId(), submission.gatewayRequestId())
                    && Objects.equals(value.celeryTaskId(), submission.celeryTaskId()))) return;
            throw new IllegalStateException("回测无法进入 queued 状态: " + runId);
        }
    }

    /** 请求取消：created/submitting/queued/running/persisting → cancelling（带 owner 归属约束）。 */
    @Override
    public boolean markCancelling(String runId, String ownerId) {
        return jdbc.update("UPDATE backtest_runs SET status = 'cancelling', current_stage = 'cancellation_requested' "
                + "WHERE run_id = ? AND owner_id = ? AND status IN ('created', 'submitting', 'queued', 'running', 'persisting')",
                runId, ownerId) == 1;
    }

    /** 确认取消：仅 cancelling → cancelled。 */
    @Override
    public boolean markCancelled(String runId) {
        return jdbc.update("UPDATE backtest_runs SET status = 'cancelled', progress = 100, current_stage = 'cancelled' "
                + "WHERE run_id = ? AND status = 'cancelling'", runId) == 1;
    }

    @Override
    public Optional<String> findCeleryTaskId(String runId) {
        return jdbc.query("SELECT celery_task_id FROM backtest_runs WHERE run_id = ? AND celery_task_id IS NOT NULL",
                (rs, rowNum) -> rs.getString("celery_task_id"), runId).stream().findFirst();
    }

    private record RunCorrelation(String status, String gatewayRequestId, String celeryTaskId) { }

    private record TimeContext(OffsetDateTime lastActivityAt, OffsetDateTime executionStartedAt) { }

    private static long wallSeconds(Map<String, Object> request) {
        Object limitsValue = request.get("limits");
        if (limitsValue instanceof Map<?, ?> limits) {
            Object value = limits.get("wallSeconds");
            if (value instanceof Number number) return number.longValue();
            if (value != null) {
                try {
                    return Long.parseLong(value.toString());
                } catch (NumberFormatException ignored) {
                    return 0L;
                }
            }
        }
        return 0L;
    }

    private BacktestRunResponse mapListItem(ResultSet rs, int rowNum) throws SQLException {
        BacktestRunResponse response = BacktestRunResponse.from(mapOne(rs, rowNum), rs.getString("catalog_strategy_name"),
                rs.getString("catalog_dataset_name"),
                readNullableDouble(rs, "total_return"), readNullableDouble(rs, "max_drawdown"),
                rs.getBoolean("catalog_strategy_deleted"));
        return withCurrentPointsBalance(rs, response);
    }

    private BacktestRunResponse mapDetail(ResultSet rs, int rowNum) throws SQLException {
        BacktestRunResponse response = BacktestRunResponse.from(mapOne(rs, rowNum), rs.getString("catalog_strategy_name"),
                rs.getString("catalog_dataset_name"),
                readNullableDouble(rs, "total_return"), readNullableDouble(rs, "max_drawdown"),
                rs.getBoolean("catalog_strategy_deleted"));
        return withCurrentPointsBalance(rs, response);
    }

    /**
     * 创建时的余额属于不可变请求快照；存在结算记录后，对外 Run 视图改用账户当前余额，
     * 避免成功回测已释放冻结积分却仍回放创建时 heldPoints 的不一致。
     */
    private BacktestRunResponse withCurrentPointsBalance(ResultSet rs, BacktestRunResponse response)
            throws SQLException {
        java.math.BigDecimal available = rs.getBigDecimal("current_available_points");
        java.math.BigDecimal held = rs.getBigDecimal("current_held_points");
        if (available == null && held == null) return response;
        Map<String, Object> balance = new LinkedHashMap<>();
        if (available != null) balance.put("availablePoints", available);
        if (held != null) balance.put("heldPoints", held);
        return response.withPointsBalance(balance);
    }

    private BacktestRunSnapshot mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestRunSnapshot(
                rs.getString("run_id"), rs.getString("owner_id"), rs.getString("strategy_version_id"),
                BacktestRunStatus.valueOf(rs.getString("status").toUpperCase()), rs.getInt("progress"),
                rs.getString("current_stage"), rs.getString("idempotency_key"),
                readJson(rs.getString("request_json")), rs.getObject("created_at", OffsetDateTime.class),
                rs.getBigDecimal("quoted_points"), rs.getBigDecimal("held_points"),
                rs.getInt("pricing_policy_version"), rs.getObject("quote_expires_at", OffsetDateTime.class),
                rs.getString("parent_run_id"), rs.getInt("retry_no"), rs.getString("error_code"));
    }

    private String writeJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BacktestValidationException("回测请求快照无法序列化");
        }
    }

    private static Double readNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private Map<String, Object> readJson(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("回测请求快照损坏", exception);
        }
    }

    /** 列表分页游标：以 (createdAt, runId) 定位，Base64Url 编码，无填充。 */
    private record Cursor(OffsetDateTime createdAt, String runId) {
        static String encode(BacktestRunResponse item) {
            String value = item.createdAt() + "|" + item.runId();
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int split = decoded.indexOf('|');
                if (split <= 0 || split == decoded.length() - 1) throw new IllegalArgumentException();
                return new Cursor(OffsetDateTime.parse(decoded.substring(0, split)), decoded.substring(split + 1));
            } catch (RuntimeException exception) {
                throw new BacktestValidationException("回测列表分页 cursor 不合法");
            }
        }
    }
}
