package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import com.helix.quant.entitlement.EntitlementLimitChecker;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import com.helix.quant.entitlement.PointsHold;
import com.helix.quant.entitlement.PointsInsufficientException;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.strategy.StrategyCompileResult;
import com.helix.quant.strategy.StrategyCompiler;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HexFormat;
import java.util.regex.Pattern;
import com.helix.quant.system.Ids;

/**
 * 回测运行核心服务：创建（含报价、积分冻结、配额预留、Outbox 投递）、重试、列表与详情查询。
 *
 * <p>创建流程（同一事务）：校验身份与请求 → 幂等去重 → 额度校验 → 目录校验（策略版本可访问、模板须为
 * Python QWeSDK 且已发布、参数按 parameterSchema 校验、数据集 Manifest 与目录一致且 ready）→ 报价与积分
 * 校验 → 冻结请求快照（策略源码/参数/数据集 manifest/超时策略等）→ 插入运行 → 预留配额 → 冻结积分 →
 * 写 Outbox 事件（BACKTEST_SUBMIT_REQUESTED）触发提交；DuplicateKeyException 竞态时回查已有运行返回。
 *
 * <p>重试：仅 FAILED/TIMED_OUT/CANCELLED 可重试，基于父运行快照重建请求，retryNo 递增。
 * 多个构造器用于兼容不同装配程度；strategyCompiler 为可选依赖（可用时对源码做编译校验）。
 */
@Service
public class BacktestRunService {
    /** 列表默认分页大小。 */
    private static final int DEFAULT_PAGE_SIZE = 50;
    /** 列表分页大小上限。 */
    private static final int MAX_PAGE_SIZE = 200;
    /** 单次回测股票池上限。 */
    private static final int MAX_SYMBOLS = 200;
    /** ClickHouse 标识符白名单正则，用于校验 Manifest 表名，防注入。 */
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    /** 股票代码白名单正则。 */
    private static final Pattern SAFE_SYMBOL = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$");
    /** Manifest 必须提供的复权方式表映射（不复权/前复权/后复权）。 */
    private static final Set<String> REQUIRED_ADJUSTMENT_TABLES = Set.of("none", "qfq", "hfq");
    /**
     * 唯一的脚本式入口：策略自行取数并构造引擎（{@code main(runtime)}）。
     *
     * <p>单口径与双口径已合并到这一个入口——执行口径不再由入口承载，改由策略源码
     * 是否调用成对读取面板推导，见 {@link #validateStrategySource}。
     */
    private static final String SCRIPT_ENTRY_POINT = "qwesdk_script";
    /**
     * 历史脚本入口值：只作读入别名，归一后与 {@link #SCRIPT_ENTRY_POINT} 等价。
     *
     * <p>回测快照是不可变快照，历史 RunSpec 冻结的就是这两个值，重试时仍必须能解析。
     */
    private static final Set<String> SCRIPT_ENTRY_POINT_ALIASES = Set.of("qwesdk_script_v1", "qwesdk_script_v2");
    /**
     * 允许的入口集合。历史别名在 {@link #normalizeStrategyEntryPoint} 里已归一，所以这里
     * 只有归一后的两个值。
     *
     * <p><b>故意不含 {@code qwesdk_industry_rotation_v1}</b>：那是 QWeSDK Gateway 浏览器
     * 工作台的独立数据路径（自带行业指数与成分股解析，见 {@code m/strategy/industry_rotation.py}），
     * 不经 Helix 提交，Helix 也没有对应的策略版本与数据集授权链路。复权口径方案 §6.3 要求对
     * 这条路径「明确排除或单独适配」，这里选的是<b>明确排除</b>——收下它只会让 RunSpec 里出现
     * 一个本平台无法复现的入口。该决定由
     * {@code BacktestCatalogValidationTest#rejectsIndustryRotationEntryPointOnThisPlatform} 守着。
     */
    private static final Set<String> SUPPORTED_ENTRY_POINTS = Set.of("qwesdk_callback_v1", SCRIPT_ENTRY_POINT);

    private final BacktestRunRepository repository;
    private final BacktestCatalogRepository catalog;
    private final OutboxEventRepository outbox;
    private final EntitlementLimitChecker limitChecker;
    private final DatasetAuthorizationChecker datasetAuthorizations;
    private final BacktestQuoteService quoteService;
    private final PointsLedgerRepository pointsLedger;
    private final BacktestQuotaService quotaService;
    private final ObjectMapper objectMapper;
    private final BacktestTimeoutEstimator timeoutEstimator = new BacktestTimeoutEstimator();
    private StrategyCompiler strategyCompiler;

    public BacktestRunService(BacktestRunRepository repository, ObjectMapper objectMapper) {
        this(repository, null, null, null, null, null, null, null, objectMapper);
    }

    public BacktestRunService(BacktestRunRepository repository,
                              BacktestCatalogRepository catalog,
                              ObjectMapper objectMapper) {
        this(repository, catalog, null, null, null, null, null, null, objectMapper);
    }

    public BacktestRunService(BacktestRunRepository repository,
                              BacktestCatalogRepository catalog,
                              OutboxEventRepository outbox,
                              ObjectMapper objectMapper) {
        this(repository, catalog, outbox, null, null, null, null, null, objectMapper);
    }

    @Autowired
    public BacktestRunService(BacktestRunRepository repository,
                              BacktestCatalogRepository catalog,
                              OutboxEventRepository outbox,
                              EntitlementLimitChecker limitChecker,
                              DatasetAuthorizationChecker datasetAuthorizations,
                              BacktestQuoteService quoteService,
                              PointsLedgerRepository pointsLedger,
                              BacktestQuotaService quotaService,
                              ObjectMapper objectMapper) {
        this.repository = repository;
        this.catalog = catalog;
        this.outbox = outbox;
        this.limitChecker = limitChecker;
        this.datasetAuthorizations = datasetAuthorizations;
        this.quoteService = quoteService;
        this.pointsLedger = pointsLedger;
        this.quotaService = quotaService;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setStrategyCompiler(StrategyCompiler strategyCompiler) {
        this.strategyCompiler = strategyCompiler;
    }

    public BacktestRunService(BacktestRunRepository repository,
                              BacktestCatalogRepository catalog,
                              OutboxEventRepository outbox,
                              EntitlementLimitChecker limitChecker,
                              DatasetAuthorizationChecker datasetAuthorizations,
                              BacktestQuoteService quoteService,
                              PointsLedgerRepository pointsLedger,
                              ObjectMapper objectMapper) {
        this(repository, catalog, outbox, limitChecker, datasetAuthorizations, quoteService,
                pointsLedger, null, objectMapper);
    }

    public BacktestRunService(BacktestRunRepository repository,
                              BacktestCatalogRepository catalog,
                              OutboxEventRepository outbox,
                              EntitlementLimitChecker limitChecker,
                              DatasetAuthorizationChecker datasetAuthorizations,
                              ObjectMapper objectMapper) {
        this(repository, catalog, outbox, limitChecker, datasetAuthorizations, null, null, objectMapper);
    }

    /**
     * 创建一次回测运行。
     *
     * @param ownerId        发起人（归属人）
     * @param idempotencyKey 幂等键（长度 8-200），同 (ownerId, key) 重复请求返回首次结果
     * @param request        创建请求
     * @return 运行视图（含积分余额）
     * @throws BacktestValidationException 入参/目录/额度等校验失败
     * @throws PointsInsufficientException 可用积分不足
     * @implNote 副作用：插入运行、预留配额、冻结积分、写 Outbox 事件。
     */
    @Transactional
    public BacktestRunResponse create(String ownerId, String idempotencyKey, CreateBacktestRequest request) {
        return createInternal(ownerId, idempotencyKey, request, null, 0);
    }

    /**
     * 基于一次终态运行发起重试。
     *
     * @param idempotencyKey 幂等键，重复请求返回首次重试结果
     * @throws BacktestNotFoundException      父运行不存在或非本人
     * @throws BacktestRetryConflictException 父运行状态不可重试
     */
    @Transactional
    public BacktestRunResponse retry(String ownerId, String runId, String idempotencyKey) {
        validateIdentity(ownerId, idempotencyKey);
        var existing = repository.findByIdempotencyKey(ownerId, idempotencyKey);
        if (existing.isPresent()) {
            return BacktestRunResponse.from(existing.get());
        }
        BacktestRunSnapshot parent = repository.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        if (!isRetryable(parent.status())) {
            throw new BacktestRetryConflictException(runId, parent.status());
        }
        CreateBacktestRequest request = requestFromSnapshot(parent.requestSnapshot());
        return createInternal(ownerId, idempotencyKey, request, parent.runId(), parent.retryNo() + 1);
    }

    @Transactional
    private BacktestRunResponse createInternal(String ownerId, String idempotencyKey,
                                               CreateBacktestRequest request,
                                               String parentRunId, int retryNo) {
        validate(ownerId, idempotencyKey, request);
        var existing = repository.findByIdempotencyKey(ownerId, idempotencyKey);
        if (existing.isPresent()) {
            return BacktestRunResponse.from(existing.get());
        }
        if (limitChecker != null) {
            limitChecker.check(ownerId, request);
        }

        StrategyVersionRecord strategyVersion = null;
        DatasetVersionRecord datasetVersion = null;
        TemplateVersionRecord templateVersion = null;
        String requestedEntryPoint = normalizeStrategyEntryPoint(request.strategyEntryPoint());
        String requestedSignalMode = normalizeAdjustmentMode(request.dataset().adjustmentMode());
        if ("qwesdk_callback_v1".equals(requestedEntryPoint) && !"hfq".equals(requestedSignalMode)) {
            throw new BacktestValidationException("qwesdk_callback_v1 固定使用后复权(HFQ)信号数据");
        }
        if ("qwesdk_callback_v1".equals(requestedEntryPoint)
                && request.executionAdjustmentMode() != null
                && !"none".equals(normalizeExecutionAdjustmentMode(request.executionAdjustmentMode()))) {
            throw new BacktestValidationException("qwesdk_callback_v1 固定使用不复权(raw)成交，executionAdjustmentMode=none");
        }
        // 回调 v1 的双口径由平台固定；脚本入口仍由源码推导执行口径。
        String derivedExecutionMode = "qwesdk_callback_v1".equals(requestedEntryPoint)
                ? "none" : requestedSignalMode;
        if (catalog != null) {
            strategyVersion = catalog.findStrategyVersion(request.strategyVersionId())
                    .orElseThrow(() -> new BacktestValidationException("strategyVersionId 不存在或不可用"));
            validateStrategyVersionAccess(ownerId, strategyVersion);
            if (strategyVersion.templateVersionId() != null) {
                templateVersion = catalog.findTemplateVersion(strategyVersion.templateVersionId())
                        .orElseThrow(() -> new BacktestValidationException("模板版本不存在"));
                if (!"published".equals(templateVersion.status())) {
                    throw new BacktestValidationException("模板版本必须已发布");
                }
                if (!"python".equalsIgnoreCase(templateVersion.language())
                        || !"qwesdk".equalsIgnoreCase(templateVersion.sdkType())) {
                    throw new BacktestValidationException("模板版本必须使用 Python QWeSDK");
                }
            }
            String strategyEntryPoint = requestedEntryPoint;
            String compiledExecutionMode = validateStrategySource(strategyVersion, strategyEntryPoint);
            if (compiledExecutionMode != null) {
                derivedExecutionMode = compiledExecutionMode;
            }
            ParameterSchemaValidator.validate(request.parameters(), strategyVersion.parameterSchema());
            datasetVersion = catalog.findDatasetVersion(request.dataset().id(), request.dataset().version())
                    .orElseThrow(() -> new BacktestValidationException("dataset 版本不存在"));
            if (datasetAuthorizations != null) {
                datasetAuthorizations.requireAccess(ownerId, datasetVersion.id(), datasetVersion.version());
            }
            if (!datasetVersion.manifestHash().equals(request.dataset().manifestHash())) {
                throw new BacktestValidationException("dataset manifestHash 与目录不一致");
            }
            if (!normalizeAdjustmentMode(datasetVersion.adjustmentMode())
                    .equals(normalizeAdjustmentMode(request.dataset().adjustmentMode()))) {
                throw new BacktestValidationException("dataset adjustmentMode 与目录不一致");
            }
            if (!"ready".equals(datasetVersion.lifecycleStatus())) {
                throw new BacktestValidationException("dataset 生命周期状态不允许回测");
            }
            if (!"ready".equals(datasetVersion.qualityStatus())) {
                throw new BacktestValidationException("dataset 质量状态不允许回测");
            }
            validateClickHouseManifest(datasetVersion);
            if (request.dateRange().start().isBefore(datasetVersion.coverageStart())
                    || request.dateRange().end().isAfter(effectiveBacktestEnd(datasetVersion))) {
                throw new BacktestValidationException("dateRange 超出 dataset 覆盖范围");
            }
        }

        BacktestQuote quote = quoteService == null ? zeroQuote() : quoteService.quote(ownerId, request);
        if (quote.quotedPoints().compareTo(quote.availablePoints()) > 0) {
            throw new PointsInsufficientException(quote.quotedPoints(), quote.availablePoints());
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("strategyVersionId", request.strategyVersionId());
        if (strategyVersion != null && strategyVersion.strategyName() != null) {
            snapshot.put("strategyName", strategyVersion.strategyName());
        }
        snapshot.put("parameters", copyParameters(request.parameters()));
        snapshot.put("symbols", normalizeSymbols(request.symbols()));
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put("id", request.dataset().id());
        dataset.put("version", request.dataset().version());
        dataset.put("manifestHash", request.dataset().manifestHash());
        String adjustmentMode = normalizeAdjustmentMode(request.dataset().adjustmentMode());
        dataset.put("adjustmentMode", adjustmentMode);
        if (datasetVersion != null && datasetVersion.displayName() != null && !datasetVersion.displayName().isBlank()) {
            dataset.put("displayName", datasetVersion.displayName().trim());
        }
        snapshot.put("dataset", dataset);
        // 冻结执行口径：callback v1 由平台固定为 raw；脚本入口才使用源码推导值。
        // 请求里显式给出的值必须与生效口径一致，否则就会出现「声称 raw 成交、实际按复权价成交」
        // 的静默不一致。
        // 该值随快照进入 Outbox 与 RunSpec，也是重试重建请求的依据。
        String requestedExecutionMode = normalizeExecutionAdjustmentMode(request.executionAdjustmentMode());
        if (requestedExecutionMode != null && !requestedExecutionMode.equals(derivedExecutionMode)) {
            throw new BacktestValidationException("executionAdjustmentMode 与策略源码推导出的执行口径不一致");
        }
        String effectiveExecutionMode = requestedExecutionMode != null ? requestedExecutionMode : derivedExecutionMode;
        snapshot.put("executionAdjustmentMode", effectiveExecutionMode);
        Map<String, Object> dateRange = new LinkedHashMap<>();
        dateRange.put("start", request.dateRange().start());
        dateRange.put("end", request.dateRange().end());
        snapshot.put("dateRange", dateRange);
        snapshot.put("initialCapital", request.initialCapital());
        snapshot.put("benchmark", request.benchmark());
        snapshot.put("costModelVersionId", request.costModelVersionId());
        snapshot.put("riskRuleSetVersionId", request.riskRuleSetVersionId());
        if (strategyVersion != null) {
            snapshot.put("strategyVersionNo", strategyVersion.versionNo());
            snapshot.put("strategyCodeHash", strategyVersion.codeHash());
            snapshot.put("strategyEntryPoint", normalizeStrategyEntryPoint(request.strategyEntryPoint()));
            if (strategyVersion.code() != null && !strategyVersion.code().isBlank()) {
                snapshot.put("strategyCode", strategyVersion.code());
            }
            snapshot.put("parameterSchema", copyParameters(strategyVersion.parameterSchema()));
        }
        if (templateVersion != null) {
            snapshot.put("templateId", templateVersion.templateId());
            snapshot.put("templateVersionId", templateVersion.id());
            snapshot.put("templateVersionNo", templateVersion.versionNo());
            snapshot.put("templateLanguage", templateVersion.language());
            snapshot.put("templateSdkType", templateVersion.sdkType());
            snapshot.put("templateMinimumSdkVersion", templateVersion.minimumSdkVersion());
            snapshot.put("templateRiskLevel", templateVersion.riskLevel());
            snapshot.put("templateCodeHash", templateVersion.codeHash());
        }
        Map<String, Object> costModel = new LinkedHashMap<>();
        costModel.put("versionId", request.costModelVersionId());
        costModel.put("snapshot", Map.of());
        snapshot.put("costModel", costModel);
        Map<String, Object> riskRuleSet = new LinkedHashMap<>();
        riskRuleSet.put("versionId", request.riskRuleSetVersionId());
        riskRuleSet.put("snapshot", Map.of());
        snapshot.put("riskRuleSet", riskRuleSet);
        BacktestTimeoutEstimator.Estimate timeoutEstimate = timeoutEstimator.estimate(request,
                datasetVersion == null ? null : datasetVersion.manifestJson());
        snapshot.put("timeoutPolicy", timeoutEstimate.policy());
        snapshot.put("limits", defaultExecutionLimits(timeoutEstimate.seconds()));
        snapshot.put("runtime", Map.of("qwesdkVersion", QweSdkRuntimeVersion.CURRENT));
        if (datasetVersion != null) {
            dataset.put("frequency", "daily");
            dataset.put("sourceRef", "dataset://" + datasetVersion.id() + "/" + datasetVersion.version());
            if (datasetVersion.storageMode() != null) dataset.put("storageMode", datasetVersion.storageMode());
            if (datasetVersion.schemaVersion() != null) dataset.put("schemaVersion", datasetVersion.schemaVersion());
            if (datasetVersion.manifestJson() != null) {
                dataset.put("manifest", copyParameters(datasetVersion.manifestJson()));
                dataset.put("sourceType", "clickhouse");
            }
            if (datasetVersion.componentCoverage() != null) {
                dataset.put("componentCoverage", copyParameters(datasetVersion.componentCoverage()));
            }
            snapshot.put("datasetManifestHash", datasetVersion.manifestHash());
            snapshot.put("datasetCoverageStart", datasetVersion.coverageStart().toString());
            snapshot.put("datasetCoverageEnd", datasetVersion.coverageEnd().toString());
            snapshot.put("datasetQualityStatus", datasetVersion.qualityStatus());
            snapshot.put("datasetLifecycleStatus", datasetVersion.lifecycleStatus());
        }
        snapshot.put("quotedPoints", quote.quotedPoints());
        snapshot.put("pricingPolicyVersion", quote.policyVersion());
        snapshot.put("quoteExpiresAt", quote.expiresAt());
        snapshot.put("pricingSnapshot", quote.pricingSnapshot());
        snapshot.put("pointsBalance", Map.of(
                "availablePoints", quote.availablePoints().subtract(quote.quotedPoints()).max(java.math.BigDecimal.ZERO),
                "heldPoints", quote.heldPoints().add(quote.quotedPoints())));

        BacktestRunSnapshot created = new BacktestRunSnapshot(
                Ids.generate("bt_"), ownerId,
                request.strategyVersionId(), BacktestRunStatus.CREATED, 0, null, idempotencyKey,
                snapshot, OffsetDateTime.now(ZoneOffset.UTC), quote.quotedPoints(), quote.quotedPoints(),
                quote.policyVersion(), quote.expiresAt(), parentRunId, retryNo);
        try {
            BacktestRunSnapshot inserted = repository.insert(created);
            BacktestRunResponse response = BacktestRunResponse.from(inserted);
            if (quotaService != null) {
                quotaService.reserve(ownerId, inserted.runId());
            }
            if (pointsLedger != null) {
                PointsHold hold = pointsLedger.hold(ownerId, inserted.runId(), quote.quotedPoints());
                if (hold.amount().compareTo(quote.quotedPoints()) != 0) {
                    throw new IllegalStateException("积分冻结金额与报价不一致");
                }
                response = response.withPointsBalance(Map.of(
                        "availablePoints", hold.availableBalance(), "heldPoints", hold.heldBalance()));
            }
            if (outbox != null) {
                outbox.insert(new OutboxEvent(
                        "obx_" + inserted.runId() + "_created",
                        "backtest_run", inserted.runId(), "BACKTEST_SUBMIT_REQUESTED",
                        inserted.requestSnapshot(), inserted.createdAt()));
            }
            return response;
        } catch (DuplicateKeyException race) {
            return repository.findByIdempotencyKey(ownerId, idempotencyKey)
                    .map(BacktestRunResponse::from)
                    .orElseThrow(() -> race);
        }
    }

    private void validateIdentity(String ownerId, String idempotencyKey) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new BacktestValidationException("ownerId 不能为空");
        }
        if (idempotencyKey == null || idempotencyKey.length() < 8 || idempotencyKey.length() > 200) {
            throw new BacktestValidationException("Idempotency-Key 长度必须为 8-200");
        }
    }

    private boolean isRetryable(BacktestRunStatus status) {
        return status == BacktestRunStatus.FAILED || status == BacktestRunStatus.TIMED_OUT
                || status == BacktestRunStatus.CANCELLED;
    }

    @SuppressWarnings("unchecked")
    private CreateBacktestRequest requestFromSnapshot(Map<String, Object> snapshot) {
        if (snapshot == null) throw new BacktestValidationException("原回测快照不存在");
        try {
            Map<String, Object> dataset = (Map<String, Object>) snapshot.get("dataset");
            Map<String, Object> dateRange = (Map<String, Object>) snapshot.get("dateRange");
            if (dataset == null || dateRange == null) {
                throw new BacktestValidationException("原回测快照缺少 dataset/dateRange");
            }
            return new CreateBacktestRequest(
                    String.valueOf(snapshot.get("strategyVersionId")),
                    snapshot.get("parameters") instanceof Map<?, ?> parameters
                            ? parameters.entrySet().stream()
                            .filter(entry -> entry.getKey() instanceof String)
                            .collect(java.util.stream.Collectors.toMap(entry -> (String) entry.getKey(),
                                    Map.Entry::getValue))
                            : Map.of(),
                    symbolsFromSnapshot(snapshot.get("symbols")),
                    new CreateBacktestRequest.Dataset(
                            String.valueOf(dataset.get("id")),
                            String.valueOf(dataset.get("version")),
                            String.valueOf(dataset.get("manifestHash")),
                            String.valueOf(dataset.get("adjustmentMode"))),
                    new CreateBacktestRequest.DateRange(
                            java.time.LocalDate.parse(String.valueOf(dateRange.get("start"))),
                            java.time.LocalDate.parse(String.valueOf(dateRange.get("end")))),
                    new java.math.BigDecimal(String.valueOf(snapshot.get("initialCapital"))),
                    String.valueOf(snapshot.get("benchmark")),
                    nullableString(snapshot.get("costModelVersionId")),
                    nullableString(snapshot.get("riskRuleSetVersionId")),
                    nullableString(snapshot.get("strategyEntryPoint")),
                    nullableString(snapshot.get("executionAdjustmentMode")));
        } catch (BacktestValidationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BacktestValidationException("原回测快照无法重建请求");
        }
    }

    private String nullableString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private List<String> symbolsFromSnapshot(Object value) {
        if (!(value instanceof List<?> rawSymbols)) {
            throw new BacktestValidationException("原回测快照缺少 symbols");
        }
        List<String> symbols = new ArrayList<>();
        for (Object symbol : rawSymbols) {
            if (!(symbol instanceof String)) {
                throw new BacktestValidationException("原回测快照 symbols 格式不合法");
            }
            symbols.add((String) symbol);
        }
        return normalizeSymbols(symbols);
    }

    private BacktestQuote zeroQuote() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new BacktestQuote(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                0, now, now.plusMinutes(5), Map.of(), Map.of());
    }

    /**
     * 分页查询当前用户的运行列表。
     *
     * @param status   状态过滤（大小写不敏感，非法值抛校验异常），可空
     * @param cursor   游标，可空
     * @param pageSize 每页大小，为空取默认 50，范围 1..200
     */
    @Transactional(readOnly = true)
    public BacktestRunPage list(String ownerId, String status, String cursor, Integer pageSize) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new BacktestValidationException("认证主体缺失");
        }
        int resolvedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (resolvedPageSize < 1 || resolvedPageSize > MAX_PAGE_SIZE) {
            throw new BacktestValidationException("pageSize 必须在 1 到 200 之间");
        }
        String normalizedStatus = normalizeStatus(status);
        return repository.findPage(ownerId, normalizedStatus, blankToNull(cursor), resolvedPageSize);
    }

    /** 查询运行详情（带归属校验）；QUEUED/SUBMITTING 时附带排队位次。 */
    @Transactional(readOnly = true)
    public BacktestRunResponse get(String runId, String ownerId) {
        BacktestRunSnapshot snapshot = repository.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        BacktestRunResponse response = BacktestRunResponse.from(snapshot);
        if (snapshot.status() == BacktestRunStatus.QUEUED || snapshot.status() == BacktestRunStatus.SUBMITTING) {
            return response.withQueuedAhead(repository.countQueuedAhead(snapshot.createdAt(), snapshot.runId()));
        }
        return response;
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return null;
        String normalized = status.trim().toLowerCase(Locale.ROOT);
        try {
            BacktestRunStatus.valueOf(normalized.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BacktestValidationException("status 不是有效的回测状态");
        }
        return normalized;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private void validate(String ownerId, String idempotencyKey, CreateBacktestRequest request) {
        validateIdentity(ownerId, idempotencyKey);
        if (request == null || request.strategyVersionId() == null || request.strategyVersionId().isBlank()) {
            throw new BacktestValidationException("strategyVersionId 不能为空");
        }
        normalizeSymbols(request.symbols());
        if (request.dataset() == null || request.dataset().id() == null || request.dataset().id().isBlank()
                || request.dataset().version() == null || request.dataset().version().isBlank()
                || request.dataset().manifestHash() == null || request.dataset().manifestHash().isBlank()
                || request.dataset().adjustmentMode() == null || request.dataset().adjustmentMode().isBlank()) {
            throw new BacktestValidationException("dataset 的 id、version、manifestHash、adjustmentMode 均不能为空");
        }
        if (request.dateRange() == null || request.dateRange().start() == null || request.dateRange().end() == null
                || request.dateRange().start().isAfter(request.dateRange().end())) {
            throw new BacktestValidationException("dateRange 不合法");
        }
        if (request.initialCapital() == null || request.initialCapital().signum() <= 0) {
            throw new BacktestValidationException("initialCapital 必须大于 0");
        }
        if (request.benchmark() == null || request.benchmark().isBlank()) {
            throw new BacktestValidationException("benchmark 不能为空");
        }
        normalizeAdjustmentMode(request.dataset().adjustmentMode());
        // 执行口径的合法性在 createInternal 里校验：它需要策略源码才能推导出执行口径，
        // 而这里只做不依赖目录的浅层校验。
    }

    private List<String> normalizeSymbols(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String symbol : symbols) {
            if (symbol == null) {
                throw new BacktestValidationException("symbols 包含无效股票代码");
            }
            String value = symbol.trim();
            if (!SAFE_SYMBOL.matcher(value).matches()) {
                throw new BacktestValidationException("symbols 包含无效股票代码");
            }
            normalized.add(value);
            if (normalized.size() > MAX_SYMBOLS) {
                throw new BacktestValidationException("symbols 数量不能超过 " + MAX_SYMBOLS);
            }
        }
        return List.copyOf(normalized);
    }

    private Map<String, Object> copyParameters(Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return Map.of();
        }
        return objectMapper.convertValue(parameters,
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
    }

    /** 冻结请求快照前的数据集校验：Manifest 结构、哈希、覆盖率与表映射须与目录一致。 */
    @SuppressWarnings("unchecked")
    private void validateClickHouseManifest(DatasetVersionRecord datasetVersion) {
        // 在报价、积分冻结和 Outbox 写入前验证快照，避免无效数据集产生不可撤销的业务副作用。
        Map<String, Object> manifest = datasetVersion.manifestJson();
        if (manifest == null) {
            throw new BacktestValidationException("dataset 缺少 ClickHouse Manifest");
        }
        if (!"clickhouse".equals(String.valueOf(manifest.get("sourceType")))) {
            throw new BacktestValidationException("dataset Manifest sourceType 必须为 clickhouse");
        }
        try {
            if (!ManifestHashing.sha256(manifest, objectMapper).equals(datasetVersion.manifestHash())) {
                throw new BacktestValidationException("dataset manifestHash 与 Manifest JSON 不一致");
            }
        } catch (RuntimeException exception) {
            if (exception instanceof BacktestValidationException validationException) throw validationException;
            throw new BacktestValidationException("dataset Manifest 无法规范化");
        }
        Object datasetId = manifest.get("datasetId");
        if (datasetId != null && !datasetVersion.id().equals(String.valueOf(datasetId))) {
            throw new BacktestValidationException("dataset Manifest datasetId 与目录不一致");
        }
        Object releaseVersion = manifest.get("releaseVersion");
        if (releaseVersion != null && !datasetVersion.version().equals(String.valueOf(releaseVersion))) {
            throw new BacktestValidationException("dataset Manifest releaseVersion 与目录不一致");
        }
        Object coverageValue = manifest.get("coverage");
        if (!(coverageValue instanceof Map<?, ?> coverage)) {
            throw new BacktestValidationException("dataset Manifest 缺少 coverage");
        }
        java.time.LocalDate manifestStart = parseManifestDate(coverage.get("start"), "coverage.start");
        java.time.LocalDate manifestEnd = parseManifestDate(coverage.get("end"), "coverage.end");
        if (manifestStart.isAfter(manifestEnd)
                || !manifestStart.equals(datasetVersion.coverageStart())
                || !manifestEnd.equals(datasetVersion.coverageEnd())) {
            throw new BacktestValidationException("dataset Manifest coverage 与目录不一致");
        }
        Object componentsValue = manifest.get("components");
        if (!(componentsValue instanceof Map<?, ?> components)) {
            throw new BacktestValidationException("dataset Manifest 缺少 components");
        }
        Object dailyValue = components.get("daily");
        if (!(dailyValue instanceof Map<?, ?> daily)) {
            throw new BacktestValidationException("dataset Manifest 缺少 daily 组件");
        }
        Object database = daily.get("database");
        if (database != null && !"default".equals(String.valueOf(database))) {
            throw new BacktestValidationException("dataset Manifest database 必须为 default");
        }
        Object tablesValue = daily.get("tables");
        if (!(tablesValue instanceof Map<?, ?> tables)) {
            throw new BacktestValidationException("dataset Manifest 缺少 daily.tables");
        }
        for (String adjustmentMode : REQUIRED_ADJUSTMENT_TABLES) {
            Object table = tables.get(adjustmentMode);
            if (!(table instanceof String tableName) || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(tableName).matches()) {
                throw new BacktestValidationException("dataset Manifest 缺少合法的 " + adjustmentMode + " 表映射");
            }
        }
    }

    private java.time.LocalDate parseManifestDate(Object value, String field) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw new BacktestValidationException("dataset Manifest " + field + " 不能为空");
        }
        try {
            return java.time.LocalDate.parse(text.trim());
        } catch (java.time.format.DateTimeParseException exception) {
            throw new BacktestValidationException("dataset Manifest " + field + " 格式不合法");
        }
    }

    /**
     * 校验策略源码，并返回由源码推导出的执行口径。
     *
     * <p>脚本入口的执行口径不由入口名承载：源码调用了成对读取面板就说明它是双口径策略
     * （复权信号 + 不复权成交），返回 {@code none}；否则返回 {@code null}，由调用方
     * 沿用「执行口径等于信号口径」的旧语义。callback v1 的固定 {@code none} 由调用方在
     * 进入这里之前冻结，不依赖源码是否显式调用读取面板。
     */
    private String validateStrategySource(StrategyVersionRecord strategyVersion, String entryPoint) {
        String code = strategyVersion.code();
        if (code == null || code.isBlank()) {
            if (outbox != null) {
                throw new BacktestValidationException("策略版本缺少源码，无法提交真实回测");
            }
            return null;
        }
        if (strategyVersion.codeHash() == null || !strategyVersion.codeHash().equals(sha256(code))) {
            throw new BacktestValidationException("策略源码 codeHash 与目录不一致");
        }
        if (strategyCompiler != null && strategyCompiler.available()) {
            StrategyCompileResult compiled;
            try {
                compiled = strategyCompiler.compile(code, entryPoint);
            } catch (RuntimeException exception) {
                throw new BacktestValidationException("策略源码编译未通过");
            }
            if (compiled == null || !"success".equals(compiled.status())) {
                String message = compiled == null || compiled.message() == null || compiled.message().isBlank()
                        ? "策略源码编译未通过"
                        : compiled.message();
                throw new BacktestValidationException(message);
            }
            return compiled.executionAdjustmentMode();
        }
        // 没有编译器时退化为源码文本检查。这条路径推导不出执行口径，一律按单口径
        // 处理——宁可不放开双口径，也不能在没有依据时静默按复权价成交。
        if (SCRIPT_ENTRY_POINT.equals(entryPoint) && (!code.contains("main(") || !code.contains("runtime"))) {
            throw new BacktestValidationException("脚本策略源码必须提供 main(runtime)");
        }
        if ("qwesdk_callback_v1".equals(entryPoint)
                && (!code.contains("initialize(") || !code.contains("handle_data("))) {
            throw new BacktestValidationException("策略源码必须提供 initialize 和 handle_data");
        }
        return null;
    }

    private String normalizeStrategyEntryPoint(String value) {
        String normalized = value == null || value.isBlank() ? "qwesdk_callback_v1" : value.trim();
        // 历史脚本入口别名归一：快照冻结的旧值必须继续可用，否则历史回测无法重试。
        if (SCRIPT_ENTRY_POINT_ALIASES.contains(normalized)) {
            return SCRIPT_ENTRY_POINT;
        }
        if (!SUPPORTED_ENTRY_POINTS.contains(normalized)) {
            throw new BacktestValidationException("strategyEntryPoint 不受支持");
        }
        return normalized;
    }

    /**
     * 归一化执行口径（成交价与账本）。为空表示沿用旧语义，即执行口径等于信号口径。
     */
    private String normalizeExecutionAdjustmentMode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "none", "不复权" -> "none";
            case "qfq", "前复权" -> "qfq";
            case "hfq", "后复权" -> "hfq";
            default -> throw new BacktestValidationException("执行复权方式不受支持");
        };
    }

    private String normalizeAdjustmentMode(String value) {
        if (value == null) throw new BacktestValidationException("复权方式不能为空");
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "none", "不复权" -> "none";
            case "qfq", "前复权" -> "qfq";
            case "hfq", "后复权" -> "hfq";
            default -> throw new BacktestValidationException("复权方式不受支持");
        };
    }

    private java.time.LocalDate effectiveBacktestEnd(DatasetVersionRecord datasetVersion) {
        java.time.LocalDate end = datasetVersion.commonBacktestEnd();
        if (end == null || end.isAfter(datasetVersion.coverageEnd())) return datasetVersion.coverageEnd();
        return end;
    }

    private void validateStrategyVersionAccess(String ownerId, StrategyVersionRecord strategyVersion) {
        if (strategyVersion.strategyDeleted()) {
            throw new BacktestValidationException("策略已删除，无法发起回测");
        }
        if ("archived".equals(strategyVersion.status())) {
            throw new BacktestValidationException("策略版本已归档，不能发起回测");
        }
        if ("draft".equals(strategyVersion.status()) && !ownerId.equals(strategyVersion.ownerId())) {
            throw new BacktestValidationException("策略版本只能回测自己创建的草稿");
        }
        if (!"draft".equals(strategyVersion.status()) && !"published".equals(strategyVersion.status())) {
            throw new BacktestValidationException("策略版本状态不可用于回测");
        }
    }

    private Map<String, Object> defaultExecutionLimits(int wallSeconds) {
        return Map.of(
                "wallSeconds", wallSeconds,
                "cpuSeconds", wallSeconds,
                "memoryBytes", 4294967296L,
                "maxOutputBytes", 16 * 1024 * 1024,
                "maxProcesses", 128);
    }

    private String sha256(String value) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("策略源码摘要计算失败", exception);
        }
    }
}
