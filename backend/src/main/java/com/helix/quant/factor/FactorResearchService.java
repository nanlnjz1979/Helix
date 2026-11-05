package com.helix.quant.factor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.dataset.ExecutionManifestProjection;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 因子研究服务：管理因子定义与版本，并把「因子评价 / 因子组合回测」任务提交给外部
 * Factor Execution Gateway（QWeSDK）异步执行。
 *
 * <p><b>契约边界：</b>Helix 侧只做校验、冻结请求快照并提交/接收回调；IC、RankIC、分位组等指标
 * 在 QWeSDK 侧计算，Helix 不重复实现。请求以 {@code contractVersion} 冻结，回调结果须与冻结请求
 * 逐字段对齐（见 {@link #validateContractResult}）。</p>
 *
 * <p><b>生命周期：</b>created → queued → running → succeeded / failed / cancelled；取消先进入
 * cancelling（仅表达取消意图），待 Worker 回执 cancelled 才落终态。</p>
 *
 * <p><b>并发与幂等：</b>提交以 Idempotency-Key 去重（同键同参回放已有运行、同键异参报错）；
 * 回调按单调递增 sequence 去重，重复或过期事件被忽略。</p>
 */
@Service
public class FactorResearchService {
    // 单次研究股票池上限；契约要求显式股票池、禁止无上限全市场，超出即拒绝。
    private static final int MAX_SYMBOLS = 200;
    // 因子分类白名单，需与前端及执行侧契约的分类枚举保持一致。
    private static final Set<String> FACTOR_CATEGORIES = Set.of("trend", "reversal", "volatility", "liquidity", "size", "other");
    // 股票代码白名单：字母或数字开头，其后仅允许字母数字与 . _ -，总长 1~32。
    private static final Pattern SAFE_SYMBOL = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$");
    /** ClickHouse 表名白名单：只允许字母/数字/下划线，与 QWeSDK 侧一致。 */
    private static final java.util.regex.Pattern SAFE_CLICKHOUSE_IDENTIFIER =
            java.util.regex.Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    private static final Pattern SOURCE_CUTOFF = Pattern.compile("^[0-9]+$");
    private static final Map<String, String> AUXILIARY_DATASET_BY_ROLE = Map.of(
            "marketIndexDaily", "cn-index-daily",
            "indexConstituents", "cn-index-daily",
            "financialMetrics", "cn-stock-financials");

    private final JdbcOperations jdbc;
    private final ObjectMapper mapper;
    private final FactorExpressionValidator expressions;
    private final DatasetAuthorizationChecker datasetAuthorization;
    private final ObjectProvider<FactorResearchGatewayClient> gatewayProvider;
    private final FactorResearchTimeoutEstimator timeoutEstimator = new FactorResearchTimeoutEstimator();

    public FactorResearchService(JdbcOperations jdbc, ObjectMapper mapper, FactorExpressionValidator expressions,
                                 DatasetAuthorizationChecker datasetAuthorization,
                                 ObjectProvider<FactorResearchGatewayClient> gatewayProvider) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.expressions = expressions;
        this.datasetAuthorization = datasetAuthorization;
        this.gatewayProvider = gatewayProvider;
    }

    /** 列出当前用户可见的因子（内置因子 + 本人自建），每个因子附带其最新版本。 */
    public List<Map<String, Object>> listFactors(String ownerId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT d.factor_id, d.owner_id, d.slug, d.name, d.description, d.category, d.is_builtin, "
                        + "v.version_id, v.version_no, v.expression_json::text AS expression_json, "
                        + "v.dependencies::text AS dependencies, v.direction, v.allowed_usage::text AS allowed_usage, v.content_hash "
                        + "FROM factor_definitions d JOIN LATERAL (SELECT * FROM factor_versions fv "
                        + "WHERE fv.factor_id=d.factor_id ORDER BY fv.version_no DESC LIMIT 1) v ON TRUE "
                        + "WHERE d.is_builtin=TRUE OR d.owner_id=? ORDER BY d.is_builtin DESC, d.name", ownerId);
        return rows.stream().map(this::factorView).toList();
    }

    /** 读取单个因子（含最新版本）；不可见或不存在时抛 {@link FactorResearchNotFoundException}。 */
    public Map<String, Object> getFactor(String ownerId, String factorId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT d.factor_id, d.owner_id, d.slug, d.name, d.description, d.category, d.is_builtin, "
                        + "v.version_id, v.version_no, v.expression_json::text AS expression_json, "
                        + "v.dependencies::text AS dependencies, v.direction, v.allowed_usage::text AS allowed_usage, v.content_hash "
                        + "FROM factor_definitions d JOIN LATERAL (SELECT * FROM factor_versions fv "
                        + "WHERE fv.factor_id=d.factor_id ORDER BY fv.version_no DESC LIMIT 1) v ON TRUE "
                        + "WHERE d.factor_id=? AND (d.is_builtin=TRUE OR d.owner_id=?)", factorId, ownerId);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(factorId);
        return factorView(rows.get(0));
    }

    /** 列出某因子的全部版本（按版本号倒序）；会先做归属校验，不可见即视为不存在。 */
    public List<Map<String, Object>> listVersions(String ownerId, String factorId) {
        getFactor(ownerId, factorId);
        return jdbc.queryForList("SELECT version_id, factor_id, version_no, expression_json::text AS expression_json, dependencies::text AS dependencies, direction, allowed_usage::text AS allowed_usage, content_hash, created_at "
                        + "FROM factor_versions WHERE factor_id=? ORDER BY version_no DESC", factorId)
                .stream().map(this::factorView).toList();
    }

    /**
     * 新建因子：校验名称/方向/分类与表达式 DSL，落 factor_definitions 及其首个版本。
     * slug 由「名称小写 + 表达式内容哈希」派生，使同名同表达式的因子得到相同 slug。
     */
    @Transactional
    public Map<String, Object> createFactor(String ownerId, FactorDefinitionRequest request) {
        validateDefinition(request);
        FactorExpressionValidator.Result expression = expressions.validate(request.expression());
        String slug = "factor_" + sha256(request.name().trim().toLowerCase() + ":" + expression.contentHash()).substring(0, 20);
        String factorId = id("fac_");
        String versionId = id("facv_");
        jdbc.update("INSERT INTO factor_definitions (factor_id, owner_id, slug, name, description, category, is_builtin) VALUES (?, ?, ?, ?, ?, ?, FALSE)",
                factorId, ownerId, slug, request.name().trim(), safeDescription(request.description()), normalizeCategory(request.category()));
        insertVersion(versionId, factorId, 1, expression, request.direction());
        return getFactor(ownerId, factorId);
    }

    /**
     * 为本人自建因子追加新版本（内置因子不可追加）；版本号在事务内取 MAX(version_no)+1。
     * 仅当 factor_id 属于当前用户且非内置时才允许，否则视为不存在。
     */
    @Transactional
    public Map<String, Object> createVersion(String ownerId, String factorId, FactorDefinitionRequest request) {
        validateDefinition(request);
        FactorExpressionValidator.Result expression = expressions.validate(request.expression());
        List<Integer> owned = jdbc.query("SELECT 1 FROM factor_definitions WHERE factor_id=? AND owner_id=? AND is_builtin=FALSE",
                (rs, row) -> rs.getInt(1), factorId, ownerId);
        if (owned.isEmpty()) throw new FactorResearchNotFoundException(factorId);
        int next = jdbc.queryForObject("SELECT COALESCE(MAX(version_no),0)+1 FROM factor_versions WHERE factor_id=?", Integer.class, factorId);
        String versionId = id("facv_");
        insertVersion(versionId, factorId, next, expression, request.direction());
        return getFactor(ownerId, factorId);
    }

    private void insertVersion(String versionId, String factorId, int number,
                               FactorExpressionValidator.Result expression, String direction) {
        // allowed_usage 固定为 historical_evaluation：当前契约仅允许历史评价用途，不可用于实盘/模拟。
        String allowed = json(List.of("historical_evaluation"));
        jdbc.update("INSERT INTO factor_versions (version_id, factor_id, version_no, expression_json, dependencies, direction, allowed_usage, content_hash) "
                        + "VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, ?::jsonb, ?)",
                versionId, factorId, number, json(expression.expression()), json(expression.dependencies().stream().sorted().toList()),
                direction, allowed, expression.contentHash());
    }

    /**
     * 提交一次因子评价（factor_evaluation）运行。
     *
     * <p>流程：校验参数 → 冻结请求快照（含 contractVersion 与 idempotencyRequest）→ 幂等去重 →
     * 落 created 状态 → 提交网关。网关不可用或提交失败时直接标记 failed，避免留下永远悬挂的任务。</p>
     *
     * @param idempotencyKey 必填，长度 ≤160；同键同参回放已有运行，同键异参抛 {@link IllegalArgumentException}
     */
    @Transactional
    public Map<String, Object> createRun(String ownerId, String idempotencyKey, FactorResearchRunRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 160) {
            throw new IllegalArgumentException("Idempotency-Key 不合法");
        }
        if (request == null || request.factorVersionId() == null || request.datasetId() == null
                || request.datasetVersion() == null || request.startDate() == null || request.endDate() == null) {
            throw new IllegalArgumentException("因子研究运行参数不完整");
        }
        Map<String, Object> version = findVersion(ownerId, request.factorVersionId());
        Map<String, Object> dataset = findDataset(ownerId, request);
        validateRunInput(request, dataset);
        Map<String, Object> universe = validateUniverse(request.universe());
        String runId = id("fr_");
        String requestId = id("obx_");
        Map<String, Object> datasetSpec = new LinkedHashMap<>();
        datasetSpec.put("id", request.datasetId());
        datasetSpec.put("version", request.datasetVersion());
        datasetSpec.put("manifestHash", dataset.get("manifestHash"));
        datasetSpec.put("sourceType", "clickhouse");
        datasetSpec.put("frequency", "daily");
        datasetSpec.put("adjustmentMode", request.adjustmentMode());
        // 财务字段走独立辅助数据集；versioned_base 的指数股票池还必须冻结成分快照。
        LinkedHashSet<String> auxiliaryRoles = auxiliaryRoles(
                universe, isVersionedBase(dataset), request.financialDatasetId());
        List<Map<String, Object>> auxiliary = auxiliaryComponents(
                ownerId, auxiliaryRoles, request.financialDatasetId(), request.financialDatasetVersion());
        if (isVersionedBase(dataset) || !auxiliary.isEmpty()) {
            datasetSpec.put("auxiliaryComponents", auxiliary);
        }
        datasetSpec.put("financialVisibility", financialVisibility());
        datasetSpec.put("manifest", ExecutionManifestProjection.forExecution(
                castManifest(dataset.get("manifest")), String.valueOf(dataset.get("manifestHash")), mapper));
        Map<String, Object> spec = new LinkedHashMap<>();
        // 基表路径必须使用 1.2.0；旧视图辅助数据继续冻结为 1.1.0。
        spec.put("contractVersion", contractVersion(dataset, auxiliary));
        spec.put("runId", runId);
        spec.put("requestId", requestId);
        spec.put("analysisType", "factor_evaluation");
        spec.put("factor", factorContract(version));
        spec.put("dataset", datasetSpec);
        spec.put("universe", contractUniverse(universe));
        spec.put("dateRange", Map.of("start", request.startDate().toString(), "end", request.endDate().toString()));
        spec.put("forwardPeriod", request.forwardPeriod());
        spec.put("preprocessing", request.preprocessing() == null ? Map.of() : request.preprocessing());
        Map<String, Object> timeoutPolicy = timeoutPolicy(version, universe, request.startDate(), request.endDate(), "factor_evaluation", null);
        spec.put("timeoutPolicy", timeoutPolicy);
        spec.put("limits", limits(timeoutPolicy));
        Map<String, Object> snapshot = new LinkedHashMap<>(spec);
        snapshot.put("ownerId", ownerId);
        snapshot.put("createdAt", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).toString());
        Map<String, Object> idempotencyRequest = new LinkedHashMap<>();
        idempotencyRequest.put("factorVersionId", request.factorVersionId());
        idempotencyRequest.put("datasetId", request.datasetId());
        idempotencyRequest.put("datasetVersion", request.datasetVersion());
        idempotencyRequest.put("universe", universe);
        idempotencyRequest.put("startDate", request.startDate());
        idempotencyRequest.put("endDate", request.endDate());
        idempotencyRequest.put("forwardPeriod", request.forwardPeriod());
        idempotencyRequest.put("adjustmentMode", request.adjustmentMode());
        idempotencyRequest.put("preprocessing", request.preprocessing() == null ? Map.of() : request.preprocessing());
        snapshot.put("idempotencyRequest", idempotencyRequest);
        String snapshotJson = json(snapshot);
        List<Map<String, Object>> previous = jdbc.queryForList(
                "SELECT run_id, request_snapshot::text AS request_snapshot FROM factor_research_runs WHERE owner_id=? AND idempotency_key=?",
                ownerId, idempotencyKey);
        if (!previous.isEmpty()) {
            Map<String, Object> previousSnapshot = objectMap(readJson(previous.get(0).get("request_snapshot")));
            if (!json(previousSnapshot.get("idempotencyRequest")).equals(json(idempotencyRequest))) {
                throw new IllegalArgumentException("幂等键已用于不同的研究参数");
            }
            return getRun(ownerId, String.valueOf(previous.get(0).get("run_id")));
        }
        jdbc.update("INSERT INTO factor_research_runs (run_id, owner_id, factor_version_id, factor_hash, idempotency_key, request_snapshot, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?::jsonb, 'created')",
                runId, ownerId, version.get("version_id"), version.get("content_hash"), idempotencyKey, snapshotJson);
        FactorResearchGatewayClient gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            markSubmissionFailed(runId, "GATEWAY_UNAVAILABLE");
        } else {
            try {
                FactorGatewaySubmission submitted = gateway.submit(runId, spec);
                jdbc.update("UPDATE factor_research_runs SET status='queued', stage='queued', gateway_request_id=?, celery_task_id=?, updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                        submitted.gatewayRequestId(), submitted.celeryTaskId(), runId);
            } catch (FactorGatewaySubmissionException exception) {
                markSubmissionFailed(runId, exception.code());
            } catch (RuntimeException exception) {
                markSubmissionFailed(runId, "GATEWAY_SUBMISSION_FAILED");
            }
        }
        return getRun(ownerId, runId);
    }

    /**
     * 提交一次因子组合回测（portfolio_backtest）运行。结构与 {@link #createRun} 一致，
     * 额外携带组合参数（调仓频率/持股数/权重/基准）。新请求可冻结指数或显式股票池；
     * 旧请求未提供股票池时保留 all_observed_symbols 兼容语义。
     */
    @Transactional
    public Map<String, Object> createPortfolioRun(String ownerId, String idempotencyKey,
                                                  FactorPortfolioRunRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 160) {
            throw new IllegalArgumentException("Idempotency-Key 不合法");
        }
        if (request == null || request.factorVersionId() == null || request.datasetId() == null
                || request.datasetVersion() == null || request.startDate() == null || request.endDate() == null
                || request.adjustmentMode() == null) {
            throw new IllegalArgumentException("因子组合回测参数不完整");
        }
        Map<String, Object> universe = portfolioUniverse(request);
        FactorResearchRunRequest base = new FactorResearchRunRequest(request.factorVersionId(), request.datasetId(),
                request.datasetVersion(), universe, request.startDate(), request.endDate(), 1,
                request.adjustmentMode(), Map.of());
        Map<String, Object> portfolio = portfolioParameters(request);
        Map<String, Object> version = findVersion(ownerId, request.factorVersionId());
        Map<String, Object> dataset = findDataset(ownerId, base);
        validateRunInput(base, dataset);
        String runId = id("fr_");
        String requestId = id("obx_");
        Map<String, Object> datasetSpec = new LinkedHashMap<>();
        datasetSpec.put("id", request.datasetId());
        datasetSpec.put("version", request.datasetVersion());
        datasetSpec.put("manifestHash", dataset.get("manifestHash"));
        datasetSpec.put("sourceType", "clickhouse");
        datasetSpec.put("frequency", "daily");
        datasetSpec.put("adjustmentMode", request.adjustmentMode());
        // versioned_base 的指数股票池/固定基准必须使用冻结快照，财务字段继续按可见日 as-of。
        LinkedHashSet<String> auxiliaryRoles = auxiliaryRoles(
                universe, isVersionedBase(dataset), request.financialDatasetId());
        if (isVersionedBase(dataset) && portfolio.get("benchmark") instanceof String benchmark
                && !benchmark.isBlank()) {
            auxiliaryRoles.add("marketIndexDaily");
        }
        List<Map<String, Object>> auxiliary = auxiliaryComponents(
                ownerId, auxiliaryRoles, request.financialDatasetId(), request.financialDatasetVersion());
        if (isVersionedBase(dataset) || !auxiliary.isEmpty()) {
            datasetSpec.put("auxiliaryComponents", auxiliary);
        }
        datasetSpec.put("financialVisibility", financialVisibility());
        datasetSpec.put("manifest", ExecutionManifestProjection.forExecution(
                castManifest(dataset.get("manifest")), String.valueOf(dataset.get("manifestHash")), mapper));
        Map<String, Object> spec = new LinkedHashMap<>();
        // 基表路径必须使用 1.2.0；旧视图辅助数据继续冻结为 1.1.0。
        spec.put("contractVersion", contractVersion(dataset, auxiliary));
        spec.put("analysisType", "portfolio_backtest");
        spec.put("runId", runId);
        spec.put("requestId", requestId);
        spec.put("factor", factorContract(version));
        spec.put("dataset", datasetSpec);
        spec.put("universe", contractUniverse(universe));
        spec.put("dateRange", Map.of("start", request.startDate().toString(), "end", request.endDate().toString()));
        spec.put("forwardPeriod", 1);
        spec.put("preprocessing", Map.of());
        spec.put("portfolio", portfolio);
        Map<String, Object> timeoutPolicy = timeoutPolicy(version, universe, request.startDate(), request.endDate(), "portfolio_backtest", portfolio);
        spec.put("timeoutPolicy", timeoutPolicy);
        spec.put("limits", limits(timeoutPolicy));
        Map<String, Object> idempotencyRequest = new LinkedHashMap<>();
        idempotencyRequest.put("analysisType", "portfolio_backtest");
        idempotencyRequest.put("factorVersionId", request.factorVersionId());
        idempotencyRequest.put("datasetId", request.datasetId());
        idempotencyRequest.put("datasetVersion", request.datasetVersion());
        idempotencyRequest.put("universe", universe);
        idempotencyRequest.put("startDate", request.startDate());
        idempotencyRequest.put("endDate", request.endDate());
        idempotencyRequest.put("adjustmentMode", request.adjustmentMode());
        idempotencyRequest.put("portfolio", portfolio);
        Map<String, Object> snapshot = new LinkedHashMap<>(spec);
        snapshot.put("ownerId", ownerId);
        snapshot.put("createdAt", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).toString());
        snapshot.put("idempotencyRequest", idempotencyRequest);
        String snapshotJson = json(snapshot);
        List<Map<String, Object>> previous = jdbc.queryForList(
                "SELECT run_id, request_snapshot::text AS request_snapshot FROM factor_research_runs WHERE owner_id=? AND idempotency_key=?",
                ownerId, idempotencyKey);
        if (!previous.isEmpty()) {
            Map<String, Object> previousSnapshot = objectMap(readJson(previous.get(0).get("request_snapshot")));
            if (!json(previousSnapshot.get("idempotencyRequest")).equals(json(idempotencyRequest))) {
                throw new IllegalArgumentException("幂等键已用于不同的研究参数");
            }
            return getRun(ownerId, String.valueOf(previous.get(0).get("run_id")));
        }
        jdbc.update("INSERT INTO factor_research_runs (run_id, owner_id, factor_version_id, factor_hash, idempotency_key, request_snapshot, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?::jsonb, 'created')",
                runId, ownerId, version.get("version_id"), version.get("content_hash"), idempotencyKey, snapshotJson);
        FactorResearchGatewayClient gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            markSubmissionFailed(runId, "GATEWAY_UNAVAILABLE");
        } else {
            try {
                FactorGatewaySubmission submitted = gateway.submit(runId, spec);
                jdbc.update("UPDATE factor_research_runs SET status='queued', stage='queued', gateway_request_id=?, celery_task_id=?, updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                        submitted.gatewayRequestId(), submitted.celeryTaskId(), runId);
            } catch (FactorGatewaySubmissionException exception) {
                markSubmissionFailed(runId, exception.code());
            } catch (RuntimeException exception) {
                markSubmissionFailed(runId, "GATEWAY_SUBMISSION_FAILED");
            }
        }
        return getRun(ownerId, runId);
    }

    /** 列出当前用户最近 100 条研究运行（按创建时间倒序）。 */
    public List<Map<String, Object>> listRuns(String ownerId) {
        return jdbc.queryForList("SELECT run_id, factor_version_id, factor_hash, status, progress, stage, warnings::text AS warnings, summary::text AS summary, request_snapshot::text AS request_snapshot, error_code, created_at, updated_at "
                + "FROM factor_research_runs WHERE owner_id=? ORDER BY created_at DESC LIMIT 100", ownerId)
                .stream().map(this::runView).toList();
    }

    /** 读取单条运行详情；仅本人可见，不存在时抛 {@link FactorResearchNotFoundException}。 */
    public Map<String, Object> getRun(String ownerId, String runId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM factor_research_runs WHERE run_id=? AND owner_id=?", runId, ownerId);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(runId);
        return runView(rows.get(0));
    }

    /** 读取运行结果；仅当状态为 succeeded 时可用，否则抛 {@link IllegalStateException}（控制器映射为 409）。 */
    public Map<String, Object> getResult(String ownerId, String runId) {
        Map<String, Object> run = getRun(ownerId, runId);
        if (!"succeeded".equals(run.get("status"))) throw new IllegalStateException("研究结果尚未完成");
        return objectMap(run.get("result"));
    }

    /**
     * 请求取消运行。已处于终态则原样返回；否则通知网关后把状态置为 cancelling，
     * 真正的 cancelled 由 Worker 回调确认（不把仍在运行的任务直接当终态）。
     * 网关不可用时抛异常，取消意图不落库。
     */
    @Transactional
    public Map<String, Object> cancel(String ownerId, String runId) {
        Map<String, Object> run = getRun(ownerId, runId);
        String status = String.valueOf(run.get("status"));
        if (Set.of("succeeded", "failed", "cancelled").contains(status)) return run;
        FactorResearchGatewayClient gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) throw new IllegalStateException("因子研究执行服务暂不可用，取消请求未发送");
        gateway.cancel(runId);
        // Worker 确认取消前只能记录取消意图，不能把尚在运行的任务当作终态。
        jdbc.update("UPDATE factor_research_runs SET status='cancelling', stage='cancelling', updated_at=CURRENT_TIMESTAMP WHERE run_id=? AND owner_id=? AND status NOT IN ('succeeded','failed','cancelled')",
                runId, ownerId);
        return getRun(ownerId, runId);
    }

    /**
     * 接收网关上报的运行事件回调（内部接口）。
     *
     * <p>幂等与顺序：先按 celeryTaskId 校验来源（见 {@link #verifyTask}），再以单调递增 sequence
     * 去重——序号不大于已记录值的事件直接丢弃，并以 callback_id 唯一约束兜底重复投递。运行行在处理
     * 期间加行锁，保证序号分配不被并发回调撞号。终态运行不再被事件改写；cancelling 期间除 cancelled
     * 外只更新进度、不改变状态。</p>
     */
    @Transactional
    public void acceptEvent(String runId, Map<String, Object> event) {
        if (!runId.equals(event.get("runId")) || !(event.get("eventId") instanceof String eventId)
                || !(event.get("sequence") instanceof Number sequence) || !(event.get("type") instanceof String type)) {
            throw new IllegalArgumentException("因子运行回调事件无效");
        }
        Map<String, Object> run = rawRunForUpdate(runId);
        verifyTask(run, event.get("celeryTaskId"));
        long seq = sequence.longValue();
        if (seq <= ((Number) run.get("callback_sequence")).longValue()) return;
        int inserted = jdbc.update("INSERT INTO factor_research_callbacks(callback_id, run_id, sequence, callback_type) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                eventId, runId, seq, type);
        if (inserted == 0) return;
        Map<String, Object> payload = objectMap(event.get("payload"));
        int progress = Math.max(0, Math.min(100, integer(payload.get("progress"), 0)));
        String nextStatus = switch (type.toLowerCase()) {
            case "queued" -> "queued";
            case "succeeded" -> "running";
            case "failed", "timed_out" -> "failed";
            case "cancelled" -> "cancelled";
            default -> "running";
        };
        String current = String.valueOf(run.get("status"));
        if (Set.of("succeeded", "failed", "cancelled").contains(current)) return;
        Map<String, Object> progressDetail = walkForwardProgressDetail(payload);
        if ("cancelling".equals(current) && !"cancelled".equals(nextStatus)) {
            if (progressDetail == null) {
                jdbc.update("UPDATE factor_research_runs SET callback_sequence=?, progress=GREATEST(progress, ?), updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                        seq, progress, runId);
            } else {
                jdbc.update("UPDATE factor_research_runs SET callback_sequence=?, progress=GREATEST(progress, ?), "
                                + "summary=COALESCE(summary, '{}'::jsonb) || jsonb_build_object('progressDetail', ?::jsonb), "
                                + "updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                        seq, progress, json(progressDetail), runId);
            }
            return;
        }
        if (progressDetail == null) {
            jdbc.update("UPDATE factor_research_runs SET callback_sequence=?, status=?, progress=GREATEST(progress, ?), stage=?, error_code=?, updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                    seq, nextStatus, progress, payload.getOrDefault("stage", type), payload.get("errorCode"), runId);
        } else {
            jdbc.update("UPDATE factor_research_runs SET callback_sequence=?, status=?, progress=GREATEST(progress, ?), stage=?, error_code=?, "
                            + "summary=COALESCE(summary, '{}'::jsonb) || jsonb_build_object('progressDetail', ?::jsonb), "
                            + "updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                    seq, nextStatus, progress, payload.getOrDefault("stage", type), payload.get("errorCode"),
                    json(progressDetail), runId);
        }
    }

    /**
     * 接收网关上报的最终结果回调（内部接口）。
     *
     * <p>若请求快照含 contractVersion，则先按契约校验结果与冻结请求一致（见
     * {@link #validateContractResult}）；已落终态且已有结果的运行直接忽略重复投递。结果回调以
     * {@code runId + "_result"} 作为固定 callback_id 保证只落库一次。</p>
     */
    @Transactional
    public void acceptResult(String runId, Map<String, Object> result) {
        if (!runId.equals(result.get("runId")) || !Set.of("succeeded", "failed", "cancelled").contains(result.get("status"))) {
            throw new IllegalArgumentException("因子运行结果无效");
        }
        Map<String, Object> run = rawRunForUpdate(runId);
        verifyTask(run, result.get("celeryTaskId"));
        Map<String, Object> requestSnapshot = objectMap(run.get("request_snapshot"));
        if (requestSnapshot.containsKey("contractVersion")) {
            validateContractResult(requestSnapshot, runId, result);
        }
        String currentStatus = String.valueOf(run.get("status"));
        if (Set.of("succeeded", "failed", "cancelled").contains(currentStatus) && run.get("result") != null) return;
        long seq = ((Number) run.get("callback_sequence")).longValue() + 1;
        String callbackId = runId + "_result";
        int inserted = jdbc.update("INSERT INTO factor_research_callbacks(callback_id, run_id, sequence, callback_type) VALUES (?, ?, ?, 'result') ON CONFLICT DO NOTHING",
                callbackId, runId, seq);
        if (inserted == 0) return;
        String resultStatus = Set.of("succeeded", "failed", "cancelled").contains(currentStatus)
                ? currentStatus : String.valueOf(result.get("status"));
        // 合并而不是覆盖摘要，保留运行期间最后一条 Walk-forward 窗口进度元数据。
        jdbc.update("UPDATE factor_research_runs SET callback_sequence=?, status=?, progress=100, stage='completed', warnings=?::jsonb, summary=COALESCE(summary, '{}'::jsonb) || ?::jsonb, result=?::jsonb, error_code=?, updated_at=CURRENT_TIMESTAMP WHERE run_id=?",
                seq, resultStatus, json(result.getOrDefault("warnings", List.of())), json(result.getOrDefault("summary", Map.of())),
                json(result), result.get("errorCode"), runId);
    }

    // 读取版本并做可见性校验：内置因子的版本对所有人可见，自建因子的版本仅 owner 可见。
    private Map<String, Object> findVersion(String ownerId, String versionId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT v.version_id, v.version_no, v.factor_id, v.expression_json::text AS expression_json, v.content_hash, v.direction, d.category, d.owner_id, d.is_builtin "
                + "FROM factor_versions v JOIN factor_definitions d USING(factor_id) WHERE v.version_id=? AND (d.is_builtin=TRUE OR d.owner_id=?)",
                versionId, ownerId);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(versionId);
        Map<String, Object> version = rows.get(0);
        version.put("expression", readJson(version.remove("expression_json")));
        return version;
    }

    // 将库内版本行映射为提交给执行侧的 factor 契约对象（字段名/口径需与 QWeSDK 约定一致）。
    private Map<String, Object> factorContract(Map<String, Object> version) {
        Map<String, Object> factor = new LinkedHashMap<>();
        factor.put("factorId", version.get("factor_id"));
        factor.put("versionId", version.get("version_id"));
        factor.put("version", version.get("version_no"));
        factor.put("contentHash", version.get("content_hash"));
        factor.put("direction", version.get("direction"));
        factor.put("categoryId", version.get("category"));
        factor.put("expression", version.get("expression"));
        return factor;
    }

    // 把内部股票池描述翻译成契约用语：index → index（固定最新成分）、symbols → explicit、其余 → 全市场观测。
    private Map<String, Object> contractUniverse(Map<String, Object> universe) {
        if ("index".equals(universe.get("type"))) {
            return Map.of("type", "index", "indexCode", universe.get("indexCode"),
                    "membershipMode", "latest_constituents_fixed");
        }
        if ("symbols".equals(universe.get("type"))) {
            return Map.of("type", "explicit", "symbols", universe.get("symbols"));
        }
        return Map.of("type", "all_observed_symbols");
    }

    // 估算执行预算：交易日按自然日 ×5/7 粗略折算，标的数按指数成分规模近似，再交给估算器定档。
    private Map<String, Object> timeoutPolicy(Map<String, Object> version, Map<String, Object> universe,
                                              LocalDate startDate, LocalDate endDate, String analysisType,
                                              Map<String, Object> portfolio) {
        int tradingDays = (int) Math.ceil((endDate.toEpochDay() - startDate.toEpochDay() + 1) * 5.0d / 7.0d);
        int symbolCount = switch (String.valueOf(universe.get("type"))) {
            case "symbols" -> ((List<?>) universe.get("symbols")).size();
            case "index" -> switch (String.valueOf(universe.get("indexCode"))) {
                case "000016" -> 50;
                case "000300" -> 300;
                case "000905" -> 500;
                case "000852" -> 1000;
                default -> 5_000;
            };
            default -> 5_000;
        };
        WalkForwardBudget walkForwardBudget = walkForwardBudget(portfolio, startDate, endDate, tradingDays);
        FactorResearchTimeoutEstimator.Estimate estimate = timeoutEstimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(symbolCount, tradingDays, 1,
                        FactorResearchTimeoutEstimator.maxWindow(version.get("expression")), analysisType,
                        walkForwardBudget.windows(), walkForwardBudget.candidates(),
                        walkForwardBudget.validationTradingDays()));
        return estimate.asPolicy();
    }

    // Walk-forward 会按窗口重复训练与验证，因此预算必须同时计入窗口数、候选参数组合和验证期长度。
    private WalkForwardBudget walkForwardBudget(Map<String, Object> portfolio,
                                                       LocalDate startDate, LocalDate endDate,
                                                       int tradingDays) {
        if (portfolio == null || !(portfolio.get("walkForward") instanceof Map<?, ?> walkForward)
                || !Boolean.TRUE.equals(walkForward.get("enabled"))) {
            return new WalkForwardBudget(0, 0, 0);
        }
        int totalMonths = Math.max(1, (int) Math.floor(
                (endDate.toEpochDay() - startDate.toEpochDay() + 1) / 30.4375d));
        int trainingMonths = integer(walkForward.get("trainingMonths"), 36);
        int validationMonths = integer(walkForward.get("validationMonths"), 12);
        int stepMonths = integer(walkForward.get("stepMonths"), 12);
        int windows = validationMonths <= totalMonths - trainingMonths
                ? (totalMonths - trainingMonths - validationMonths) / stepMonths + 1 : 0;
        int holdingCandidates = walkForward.get("candidateHoldingCounts") instanceof List<?> holdings
                ? holdings.size() : 1;
        int frequencyCandidates = walkForward.get("candidateRebalanceFrequencies") instanceof List<?> frequencies
                ? frequencies.size() : 1;
        int validationTradingDays = Math.max(1, (int) Math.ceil(
                tradingDays * (double) validationMonths / totalMonths));
        return new WalkForwardBudget(windows, Math.max(1, holdingCandidates * frequencyCandidates),
                validationTradingDays);
    }

    private record WalkForwardBudget(int windows, int candidates, int validationTradingDays) { }

    // 提交给执行侧的硬性资源上限：行数/标的数固定，墙钟时间取估算值。
    private Map<String, Object> limits(Map<String, Object> timeoutPolicy) {
        return Map.of("maxRows", 2_000_000, "maxSymbols", 5_000,
                "wallSeconds", timeoutPolicy.get("estimatedSeconds"));
    }

    // 校验数据集访问权限，并仅接受 lifecycle/quality 均为 ready 的版本，避免对未就绪数据发起研究。
    private Map<String, Object> findDataset(String ownerId, FactorResearchRunRequest request) {
        if (datasetAuthorization != null) datasetAuthorization.requireAccess(ownerId, request.datasetId(), request.datasetVersion());
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, version, manifest_hash AS \"manifestHash\", adjustment_mode, coverage_start, coverage_end, manifest_json::text AS manifest_json "
                + "FROM dataset_versions WHERE id=? AND version=? AND lifecycle_status='ready' AND quality_status='ready'", request.datasetId(), request.datasetVersion());
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(request.datasetId() + ":" + request.datasetVersion());
        Map<String, Object> dataset = rows.get(0);
        Map<String, Object> manifest = castManifest(readJson(dataset.remove("manifest_json")));
        requireBacktestDailyExecution(manifest);
        dataset.put("manifest", manifest);
        return dataset;
    }

    private String contractVersion(Map<String, Object> dataset,
                                   List<Map<String, Object>> auxiliary) {
        Map<String, Object> manifest = castManifest(dataset.get("manifest"));
        boolean versionedBase = "versioned_base".equals(String.valueOf(manifest.get("storageMode")))
                || auxiliary.stream().anyMatch(component ->
                        "versioned_base".equals(String.valueOf(component.get("storageMode"))));
        if (versionedBase) return "1.2.0";
        return auxiliary.isEmpty() ? "1.0.0" : "1.1.0";
    }

    private void requireBacktestDailyExecution(Map<String, Object> manifest) {
        if (!"v2".equals(String.valueOf(manifest.getOrDefault("schemaVersion", "v1")))) return;
        Object capabilitiesValue = manifest.get("capabilities");
        if (!(capabilitiesValue instanceof Map<?, ?> capabilities)
                || !Boolean.TRUE.equals(capabilities.get("backtestDailyExecution"))
                || !Boolean.FALSE.equals(capabilities.get("catalogOnly"))) {
            throw new DatasetCapabilityUnsupportedException(
                    "数据集 capability 不支持因子回测：要求 backtestDailyExecution=true 且 catalogOnly=false");
        }
    }

    /** 按请求语义收集需要冻结的辅助角色；旧 current_view 只保留显式财务数据集。 */
    private LinkedHashSet<String> auxiliaryRoles(Map<String, Object> universe,
                                                  boolean mainVersionedBase,
                                                  String financialDatasetId) {
        LinkedHashSet<String> roles = new LinkedHashSet<>();
        if (financialDatasetId != null && !financialDatasetId.isBlank()) {
            roles.add("financialMetrics");
        }
        if (mainVersionedBase && universe != null && "index".equals(universe.get("type"))) {
            roles.add("indexConstituents");
        }
        return roles;
    }

    private boolean isVersionedBase(Map<String, Object> dataset) {
        Map<String, Object> manifest = castManifest(dataset.get("manifest"));
        return "versioned_base".equals(String.valueOf(manifest.get("storageMode")));
    }

    /**
     * 冻结本次运行使用的辅助数据集角色。
     *
     * <p>同一数据集承担多个角色时只查询、鉴权一次；每个角色仍独立校验 Manifest
     * 中固定的 executionMappings 并生成自己的 projectionHash。versioned_base
     * 角色只允许物理基表，不允许 qv_* 视图。</p>
     */
    private List<Map<String, Object>> auxiliaryComponents(String ownerId,
                                                          LinkedHashSet<String> roles,
                                                          String financialDatasetId,
                                                          String financialDatasetVersion) {
        if (roles.isEmpty()) return List.of();
        Map<String, Map<String, Object>> loadedByDatasetId = new LinkedHashMap<>();
        Set<String> authorized = new LinkedHashSet<>();
        List<Map<String, Object>> components = new ArrayList<>();
        for (String role : roles) {
            String datasetId = "financialMetrics".equals(role)
                    ? financialDatasetId : AUXILIARY_DATASET_BY_ROLE.get(role);
            if (datasetId == null || datasetId.isBlank()) {
                throw new IllegalArgumentException("辅助数据集角色缺少目标数据集: " + role);
            }
            Map<String, Object> dataset = loadedByDatasetId.get(datasetId);
            if (dataset == null) {
                if ("financialMetrics".equals(role)) {
                    if (financialDatasetVersion == null || financialDatasetVersion.isBlank()) {
                        throw new IllegalArgumentException("指定财务数据集时必须同时指定版本");
                    }
                    dataset = loadAuxiliaryDataset(datasetId, financialDatasetVersion);
                } else {
                    dataset = loadLatestAuxiliaryDataset(datasetId);
                }
                loadedByDatasetId.put(datasetId, dataset);
            }
            String authorizationKey = datasetId + "\u0000" + dataset.get("version");
            if (authorized.add(authorizationKey) && datasetAuthorization != null) {
                datasetAuthorization.requireAccess(ownerId, datasetId, String.valueOf(dataset.get("version")));
            }
            components.add(freezeAuxiliaryComponent(role, dataset));
        }
        return List.copyOf(components);
    }

    private Map<String, Object> loadAuxiliaryDataset(String datasetId, String version) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, version, manifest_hash AS \"manifestHash\", coverage_start, coverage_end, "
                        + "manifest_json::text AS manifest_json FROM dataset_versions "
                        + "WHERE id=? AND version=? AND lifecycle_status='ready' AND quality_status='ready'",
                datasetId, version);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(datasetId + ":" + version);
        return auxiliaryDatasetRow(rows.get(0));
    }

    private Map<String, Object> loadLatestAuxiliaryDataset(String datasetId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, version, manifest_hash AS \"manifestHash\", coverage_start, coverage_end, "
                        + "manifest_json::text AS manifest_json FROM dataset_versions "
                        + "WHERE id=? AND lifecycle_status='ready' AND quality_status='ready' "
                        + "ORDER BY registered_at DESC NULLS LAST, updated_at DESC, version DESC LIMIT 1",
                datasetId);
        if (rows.isEmpty()) {
            throw new FactorResearchNotFoundException(datasetId + ":latest-ready");
        }
        return auxiliaryDatasetRow(rows.get(0));
    }

    private Map<String, Object> auxiliaryDatasetRow(Map<String, Object> row) {
        Map<String, Object> dataset = new LinkedHashMap<>(row);
        dataset.put("manifest", castManifest(readJson(dataset.remove("manifest_json"))));
        return dataset;
    }

    private Map<String, Object> freezeAuxiliaryComponent(String role, Map<String, Object> dataset) {
        Map<String, Object> manifest = castManifest(dataset.get("manifest"));
        Object mappingsValue = manifest.get("executionMappings");
        Object auxiliaryValue = mappingsValue instanceof Map<?, ?> mappings
                ? mappings.get("auxiliary") : null;
        Object table = auxiliaryValue instanceof Map<?, ?> auxiliary ? auxiliary.get(role) : null;
        if (!(table instanceof String tableName) || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(tableName).matches()) {
            throw new IllegalArgumentException("辅助数据集缺少角色 " + role + " 的固定执行表映射");
        }

        boolean versionedBase = "versioned_base".equals(String.valueOf(manifest.get("storageMode")));
        Map<String, String> sourceCutoffs = null;
        if (versionedBase) {
            Object cutoffsValue = manifest.get("sourceCutoffs");
            if (!(cutoffsValue instanceof Map<?, ?> cutoffs) || cutoffs.isEmpty()) {
                throw new IllegalArgumentException("辅助基表数据集缺少 sourceCutoffs");
            }
            Map<String, String> validatedCutoffs = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : cutoffs.entrySet()) {
                if (!(entry.getKey() instanceof String sourceTable)
                        || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(sourceTable).matches()
                        || !(entry.getValue() instanceof String cutoff)
                        || !SOURCE_CUTOFF.matcher(cutoff).matches()) {
                    throw new IllegalArgumentException("辅助基表数据集 sourceCutoffs 格式不合法");
                }
                validatedCutoffs.put(sourceTable, cutoff);
            }
            if (tableName.startsWith("qv_")) {
                throw new IllegalArgumentException("辅助基表数据集不得引用 qv_ 视图");
            }
            if (!validatedCutoffs.containsKey(tableName)) {
                throw new IllegalArgumentException(
                        "辅助基表数据集 executionMappings 表未包含在 sourceCutoffs: " + tableName);
            }
            sourceCutoffs = Map.copyOf(validatedCutoffs);
        }

        Map<String, String> coverage = Map.of(
                "start", String.valueOf(dataset.get("coverage_start")),
                "end", String.valueOf(dataset.get("coverage_end")));
        Map<String, String> executionMappings = Map.of(role, tableName);
        boolean pointInTime = "financialMetrics".equals(role);

        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", dataset.get("id"));
        projection.put("version", dataset.get("version"));
        projection.put("manifestHash", dataset.get("manifestHash"));
        projection.put("coverage", coverage);
        projection.put("qualityStatus", "ready");
        projection.put("pointInTime", pointInTime);
        projection.put("executionMappings", executionMappings);
        if (sourceCutoffs != null) {
            projection.put("storageMode", "versioned_base");
            projection.put("sourceCutoffs", sourceCutoffs);
        }
        String projectionHash = ManifestHashing.sha256Excluding(projection, "projectionHash", mapper);

        Map<String, Object> component = new LinkedHashMap<>();
        component.put("role", role);
        component.put("id", dataset.get("id"));
        component.put("version", dataset.get("version"));
        component.put("manifestHash", dataset.get("manifestHash"));
        component.put("projectionHash", projectionHash);
        component.put("coverage", coverage);
        component.put("qualityStatus", "ready");
        component.put("pointInTime", pointInTime);
        component.put("executionMappings", executionMappings);
        if (sourceCutoffs != null) {
            component.put("storageMode", "versioned_base");
            component.put("sourceCutoffs", sourceCutoffs);
        }
        return component;
    }

    /**
     * 冻结财务可见时点口径，使 Run 可复现且可审计。
     *
     * <p>财务报告期不等于可见时点：某一天只能看到当时已经披露的报告期。
     * 口径随 RunSpec 一起冻结，避免后续数据集或规则变更后旧 Run 无法解释。</p>
     */
    private Map<String, Object> financialVisibility() {
        Map<String, Object> visibility = new LinkedHashMap<>();
        visibility.put("rule",
                "visible_date = next_trading_day(min(statutory_deadline, repaired_update_date))");
        visibility.put("statutoryWindowDays", Map.of("Q1", 30, "Q2", 60, "Q3", 30, "Q4", 120));
        visibility.put("pitStatuses", List.of("verified", "approx", "unverifiable"));
        return visibility;
    }

    private Map<String, Object> castManifest(Object value) {
        if (!(value instanceof Map<?, ?> manifest)) {
            throw new IllegalStateException("数据集 Manifest 损坏");
        }
        return (Map<String, Object>) manifest;
    }

    // 校验研究区间落在数据集覆盖范围内、总跨度不超过约 10 年，并校验前瞻周期与复权口径。
    private void validateRunInput(FactorResearchRunRequest request, Map<String, Object> dataset) {
        LocalDate coverageStart = LocalDate.parse(dataset.get("coverage_start").toString());
        LocalDate coverageEnd = LocalDate.parse(dataset.get("coverage_end").toString());
        if (request.startDate().isAfter(request.endDate()) || request.startDate().isBefore(coverageStart)
                || request.endDate().isAfter(coverageEnd)) throw new IllegalArgumentException("研究日期超出数据集覆盖范围");
        if (request.endDate().toEpochDay() - request.startDate().toEpochDay() > 3653) throw new IllegalArgumentException("研究日期范围过长");
        if (request.forwardPeriod() == null || request.forwardPeriod() < 1 || request.forwardPeriod() > 252) throw new IllegalArgumentException("前瞻周期必须介于 1 到 252");
        if (!Set.of("none", "qfq", "hfq").contains(request.adjustmentMode())
                || !supportsAdjustmentMode(dataset, request.adjustmentMode())) {
            throw new IllegalArgumentException("复权口径与数据集不匹配");
        }
    }

    private boolean supportsAdjustmentMode(Map<String, Object> dataset, String requestedMode) {
        Map<String, Object> manifest = castManifest(dataset.get("manifest"));
        if ("v2".equals(String.valueOf(manifest.get("schemaVersion")))) {
            Object modesValue = manifest.get("adjustmentModes");
            return modesValue instanceof List<?> modes && modes.contains(requestedMode);
        }
        return requestedMode.equals(dataset.get("adjustment_mode"));
    }

    /**
     * 规范化并校验股票池：index 类型仅接受 6 位数字指数代码；symbols 类型要求显式非空列表、
     * 逐个通过代码白名单、去重后不超过 {@link #MAX_SYMBOLS}。禁止无上限全市场。
     */
    static Map<String, Object> validateUniverse(Map<String, Object> universe) {
        if (universe != null && "index".equals(universe.get("type"))) {
            Object rawIndexCode = universe.get("indexCode");
            if (!(rawIndexCode instanceof String indexCode) || !indexCode.matches("\\d{6}") || universe.containsKey("symbols")) {
                throw new IllegalArgumentException("指数股票池代码无效");
            }
            return Map.of("type", "index", "indexCode", indexCode);
        }
        if (universe == null || !"symbols".equals(universe.get("type"))) {
            throw new IllegalArgumentException("股票池必须是显式 symbols，禁止无上限全市场");
        }
        Object raw = universe.get("symbols");
        if (!(raw instanceof List<?> symbols) || symbols.isEmpty()) {
            throw new IllegalArgumentException("股票池 symbols 不能为空");
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (Object symbol : symbols) {
            if (!(symbol instanceof String text) || !SAFE_SYMBOL.matcher(text.trim()).matches()) {
                throw new IllegalArgumentException("股票池包含无效股票代码");
            }
            normalized.add(text.trim());
            if (normalized.size() > MAX_SYMBOLS) {
                throw new IllegalArgumentException("股票池数量不能超过 " + MAX_SYMBOLS);
            }
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("股票池 symbols 不能为空");
        }
        return Map.of("type", "symbols", "symbols", List.copyOf(normalized));
    }

    /** 新组合请求复用因子评价的有界股票池校验；旧请求缺省股票池时保持历史兼容。 */
    static Map<String, Object> portfolioUniverse(FactorPortfolioRunRequest request) {
        if (request == null || request.universe() == null) {
            return Map.of("type", "all_observed_symbols");
        }
        return validateUniverse(request.universe());
    }

    // 组合参数默认值：旧请求保持等权、沪深 300、毛收益；新请求可显式启用 A 股成本与 Walk-forward。
    static Map<String, Object> portfolioParameters(FactorPortfolioRunRequest request) {
        String frequency = request.rebalanceFrequency() == null ? "monthly" : request.rebalanceFrequency();
        int holdingCount = request.holdingCount() == null ? 30 : request.holdingCount();
        String weighting = request.weighting() == null ? "equal" : request.weighting();
        String benchmark = request.benchmark() == null ? "000300" : request.benchmark();
        String costModel = request.costModel() == null ? "none" : request.costModel();
        if (!Set.of("daily", "weekly", "monthly").contains(frequency)) throw new IllegalArgumentException("调仓频率无效");
        if (holdingCount < 1 || holdingCount > 200) throw new IllegalArgumentException("持股数量必须介于 1 到 200");
        if (!"equal".equals(weighting)) throw new IllegalArgumentException("首版仅支持等权组合");
        if (!"000300".equals(benchmark)) throw new IllegalArgumentException("首版仅支持沪深 300 基准");
        if (!Set.of("none", "cn_a_share").contains(costModel)) throw new IllegalArgumentException("成本模型无效");

        FactorPortfolioRunRequest.Execution execution = request.execution();
        Map<String, Object> executionParameters = new LinkedHashMap<>();
        executionParameters.put("initialCapital", positive(execution == null ? null : execution.initialCapital(), 1_000_000d, "初始资金"));
        executionParameters.put("commissionRate", bounded(execution == null ? null : execution.commissionRate(), 0.0001d, 0d, 0.1d, "佣金率"));
        executionParameters.put("minimumCommission", bounded(execution == null ? null : execution.minimumCommission(), 5d, 0d, 1_000d, "最低佣金"));
        executionParameters.put("stampDutyRate", bounded(execution == null ? null : execution.stampDutyRate(), 0.001d, 0d, 0.1d, "印花税率"));
        executionParameters.put("transferFeeRate", bounded(execution == null ? null : execution.transferFeeRate(), 0.00002d, 0d, 0.1d, "过户费率"));
        int lotSize = execution == null || execution.lotSize() == null ? 100 : execution.lotSize();
        if (lotSize < 1 || lotSize > 10_000) throw new IllegalArgumentException("整手股数无效");
        executionParameters.put("lotSize", lotSize);
        executionParameters.put("slippageBps", bounded(execution == null ? null : execution.slippageBps(), 5d, 0d, 1_000d, "滑点"));
        executionParameters.put("maxVolumeParticipation", bounded(execution == null ? null : execution.maxVolumeParticipation(), 0.1d, 0.000001d, 1d, "成交量参与率"));

        FactorPortfolioRunRequest.WalkForward walkForward = request.walkForward();
        Map<String, Object> walkForwardParameters = new LinkedHashMap<>();
        walkForwardParameters.put("enabled", walkForward != null && Boolean.TRUE.equals(walkForward.enabled()));
        int trainingMonths = boundedMonths(walkForward == null ? null : walkForward.trainingMonths(), 36, "训练窗口");
        int validationMonths = boundedMonths(walkForward == null ? null : walkForward.validationMonths(), 12, "验证窗口");
        int stepMonths = boundedMonths(walkForward == null ? null : walkForward.stepMonths(), 12, "滚动步长");
        if (stepMonths < validationMonths) throw new IllegalArgumentException("滚动步长不能小于验证窗口，否则样本外窗口会重叠");
        walkForwardParameters.put("trainingMonths", trainingMonths);
        walkForwardParameters.put("validationMonths", validationMonths);
        walkForwardParameters.put("stepMonths", stepMonths);
        List<Integer> holdingCandidates = walkForward == null || walkForward.candidateHoldingCounts() == null
                ? List.of(10, 20, 30) : walkForward.candidateHoldingCounts();
        if (holdingCandidates.isEmpty() || holdingCandidates.size() > 20
                || holdingCandidates.stream().anyMatch(value -> value == null || value < 1 || value > 200)) {
            throw new IllegalArgumentException("候选持股数量无效");
        }
        List<String> frequencyCandidates = walkForward == null || walkForward.candidateRebalanceFrequencies() == null
                ? List.of("weekly", "monthly") : walkForward.candidateRebalanceFrequencies();
        if (frequencyCandidates.isEmpty() || frequencyCandidates.size() > 3
                || frequencyCandidates.stream().anyMatch(value -> !Set.of("daily", "weekly", "monthly").contains(value))) {
            throw new IllegalArgumentException("候选调仓频率无效");
        }
        walkForwardParameters.put("candidateHoldingCounts", List.copyOf(holdingCandidates));
        walkForwardParameters.put("candidateRebalanceFrequencies", List.copyOf(frequencyCandidates));

        FactorPortfolioRunRequest.Acceptance acceptance = request.acceptance();
        Map<String, Object> acceptanceParameters = new LinkedHashMap<>();
        acceptanceParameters.put("targetAnnualizedReturn", bounded(
                acceptance == null ? null : acceptance.targetAnnualizedReturn(), 0.30d, 0.000001d, 1d, "目标年化收益"));
        int minimumWindows = acceptance == null || acceptance.minimumWalkForwardWindows() == null
                ? 2 : acceptance.minimumWalkForwardWindows();
        if (minimumWindows < 1 || minimumWindows > 50) throw new IllegalArgumentException("最小验证窗口数无效");
        acceptanceParameters.put("minimumWalkForwardWindows", minimumWindows);
        acceptanceParameters.put("requireCostModel", acceptance != null && Boolean.TRUE.equals(acceptance.requireCostModel()));

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("rebalanceFrequency", frequency);
        parameters.put("holdingCount", holdingCount);
        parameters.put("weighting", weighting);
        parameters.put("benchmark", benchmark);
        parameters.put("costModel", costModel);
        parameters.put("execution", executionParameters);
        parameters.put("walkForward", walkForwardParameters);
        parameters.put("acceptance", acceptanceParameters);
        return parameters;
    }

    private static double positive(Double value, double defaultValue, String label) {
        double normalized = value == null ? defaultValue : value;
        if (!Double.isFinite(normalized) || normalized <= 0) throw new IllegalArgumentException(label + "必须为正数");
        return normalized;
    }

    private static double bounded(Double value, double defaultValue, double minimum, double maximum, String label) {
        double normalized = value == null ? defaultValue : value;
        if (!Double.isFinite(normalized) || normalized < minimum || normalized > maximum) {
            throw new IllegalArgumentException(label + "超出允许范围");
        }
        return normalized;
    }

    private static int boundedMonths(Integer value, int defaultValue, String label) {
        int normalized = value == null ? defaultValue : value;
        if (normalized < 1 || normalized > 120) throw new IllegalArgumentException(label + "必须介于 1 到 120 个月");
        return normalized;
    }

    // 内部回调路径专用：按 run_id 取原始行，不附加 owner 过滤（来源已由内部签名过滤器鉴权）。
    /**
     * 读取运行行并加行锁（{@code SELECT ... FOR UPDATE}）。
     *
     * <p>回调处理是「读 callback_sequence → 加一 → 插入 → 写回」的读-改-写。两个事件并发到达时会
     * 算出同一个序号，撞上 {@code (run_id, sequence)} 唯一约束，被 {@code ON CONFLICT DO NOTHING}
     * 静默吞掉——事件就此丢失，运行状态也停在上一条。行锁把同一运行的回调串行化，不同运行之间
     * 互不阻塞。</p>
     */
    private Map<String, Object> rawRunForUpdate(String runId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM factor_research_runs WHERE run_id=? FOR UPDATE", runId);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(runId);
        return rows.get(0);
    }

    private Map<String, Object> rawRun(String runId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM factor_research_runs WHERE run_id=?", runId);
        if (rows.isEmpty()) throw new FactorResearchNotFoundException(runId);
        return rows.get(0);
    }

    // 校验回调携带的 celeryTaskId 与本运行记录一致，防止伪造/串单回调。
    private void verifyTask(Map<String, Object> run, Object callbackTask) {
        if (callbackTask == null || callbackTask.toString().isBlank()) throw new IllegalArgumentException("因子回调缺少 Celery 任务关联");
        if (!callbackTask.toString().equals(String.valueOf(run.get("celery_task_id")))) throw new IllegalArgumentException("因子回调任务关联不匹配");
    }

    /**
     * 校验回调结果符合契约 envelope：contractVersion/requestId/analysisType 必须与冻结请求一致、
     * runId 必须匹配；engineVersion/summary/warnings 字段齐备；失败结果须带合法的 error 对象。
     */
    static void validateContractResult(Map<String, Object> request, String runId, Map<String, Object> result) {
        for (String field : List.of("contractVersion", "requestId", "analysisType")) {
            if (!java.util.Objects.equals(request.get(field), result.get(field))) {
                throw new IllegalArgumentException("因子运行结果的 " + field + " 与冻结请求不匹配");
            }
        }
        if (!java.util.Objects.equals(runId, result.get("runId"))) {
            throw new IllegalArgumentException("因子运行结果的 runId 与回调不匹配");
        }
        if (!(result.get("engineVersion") instanceof String engineVersion) || engineVersion.isBlank()
                || !(result.get("summary") instanceof Map<?, ?>) || !(result.get("warnings") instanceof List<?>)) {
            throw new IllegalArgumentException("因子运行结果不符合契约 envelope");
        }
        if ("failed".equals(result.get("status"))) {
            Object rawError = result.get("error");
            if (!(rawError instanceof Map<?, ?> error)
                    || !Set.of("contractVersion", "code", "message", "retryable").stream().allMatch(error::containsKey)
                    || !Set.of("contractVersion", "code", "message", "retryable", "path").containsAll(error.keySet())
                    || !"1.0.0".equals(error.get("contractVersion"))
                    || !(error.get("code") instanceof String)
                    || !(error.get("message") instanceof String)
                    || !(error.get("retryable") instanceof Boolean)
                    || (error.containsKey("path") && error.get("path") != null && !(error.get("path") instanceof String))) {
                throw new IllegalArgumentException("失败的因子运行结果不符合契约 error envelope");
            }
        }
    }

    // 提交失败兜底：直接落 failed 并记录错误码，避免运行永远停留在 created。
    private void markSubmissionFailed(String runId, String code) {
        jdbc.update("UPDATE factor_research_runs SET status='failed', stage='submission_failed', error_code=?, updated_at=CURRENT_TIMESTAMP WHERE run_id=?", code, runId);
    }

    // 行 → 视图映射：JSON 列反序列化，snake_case 键统一转 camelCase。
    private Map<String, Object> factorView(Map<String, Object> row) {
        Map<String, Object> view = new LinkedHashMap<>();
        row.forEach((key, raw) -> {
            String outputKey = switch (key) {
                case "expression_json" -> "expression";
                case "allowed_usage" -> "allowedUsage";
                default -> camelCase(key);
            };
            view.put(outputKey, Set.of("expression_json", "dependencies", "allowed_usage").contains(key) ? readJson(raw) : raw);
        });
        return view;
    }

    // 运行行 → 视图：固定字段集转 camelCase，JSON 列反序列化，并从请求快照推导 analysisType。
    private Map<String, Object> runView(Map<String, Object> row) {
        Map<String, Object> view = new LinkedHashMap<>();
        for (String key : List.of("run_id", "factor_version_id", "factor_hash", "status", "progress", "stage", "gateway_request_id", "celery_task_id", "error_code", "created_at", "updated_at")) {
            if (row.containsKey(key)) view.put(camelCase(key), row.get(key));
        }
        for (String key : List.of("warnings", "summary", "result", "request_snapshot")) if (row.containsKey(key)) view.put(key.equals("request_snapshot") ? "requestSnapshot" : key, readJson(row.get(key)));
        if (view.get("requestSnapshot") instanceof Map<?, ?> snapshot) {
            Object analysisType = snapshot.get("analysisType");
            view.put("analysisType", analysisType == null ? "factor_evaluation" : analysisType);
        } else {
            view.put("analysisType", "factor_evaluation");
        }
        return view;
    }

    // snake_case → camelCase 转换，用于把数据库列名统一成 API 输出字段名。
    private String camelCase(String value) {
        StringBuilder result = new StringBuilder();
        boolean uppercase = false;
        for (char character : value.toCharArray()) {
            if (character == '_') uppercase = true;
            else { result.append(uppercase ? Character.toUpperCase(character) : character); uppercase = false; }
        }
        return result.toString();
    }

    private void validateDefinition(FactorDefinitionRequest request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().trim().length() > 160) throw new IllegalArgumentException("因子名称不能为空且不超过 160 个字符");
        if (request.direction() == null || !Set.of("ascending", "descending").contains(request.direction())) throw new IllegalArgumentException("因子方向无效");
        normalizeCategory(request.category());
    }

    // 分类缺省为 other；非白名单值直接报错。
    static String normalizeCategory(String category) {
        String normalized = category == null || category.isBlank() ? "other" : category.trim();
        if (!FACTOR_CATEGORIES.contains(normalized)) throw new IllegalArgumentException("因子分类无效");
        return normalized;
    }

    private String safeDescription(String description) {
        if (description == null) return "";
        if (description.length() > 2000) throw new IllegalArgumentException("因子描述过长");
        return description;
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("因子 JSON 序列化失败", exception); }
    }

    private Object readJson(Object raw) {
        if (raw == null) return null;
        try { return mapper.readValue(raw.toString(), new TypeReference<Object>() { }); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("因子研究 JSON 数据损坏", exception); }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> objectMap(Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, Object>) map;
        Object parsed = readJson(value);
        return parsed instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private int integer(Object value, int fallback) {
        try { return value == null ? fallback : Integer.parseInt(value.toString()); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    /** 从窗口进度事件提取可展示元数据；缺失或越界时保持旧版进度事件行为。 */
    private Map<String, Object> walkForwardProgressDetail(Map<String, Object> payload) {
        Object currentWindowValue = payload.get("currentWindow");
        Object totalWindowsValue = payload.get("totalWindows");
        Object candidateCountValue = payload.get("candidateCount");
        if (!(currentWindowValue instanceof Number) || !(totalWindowsValue instanceof Number)
                || !(candidateCountValue instanceof Number)) return null;
        int currentWindow = ((Number) currentWindowValue).intValue();
        int totalWindows = ((Number) totalWindowsValue).intValue();
        int candidateCount = ((Number) candidateCountValue).intValue();
        if (currentWindow < 1 || totalWindows < currentWindow || candidateCount < 1) return null;
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("currentWindow", currentWindow);
        detail.put("totalWindows", totalWindows);
        detail.put("candidateCount", candidateCount);
        return detail;
    }

    private static String id(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", ""); }

    private static String sha256(String value) {
        try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }
}
