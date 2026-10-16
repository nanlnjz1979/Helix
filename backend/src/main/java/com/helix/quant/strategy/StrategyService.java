package com.helix.quant.strategy;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 策略业务服务：负责入参校验、源码哈希计算，并把持久化委托给 {@link StrategyRepository}。
 *
 * <p>关键规则：
 * <ul>
 *   <li>每次创建/更新都会写入新版本，版本号在仓储层按 {@code MAX(version_no)+1} 单调递增；</li>
 *   <li>源码哈希统一为 {@code sha256:<hex>}，用于判定代码是否发生变化；</li>
 *   <li>入口契约（{@code parameters.strategyEntryPoint}）决定源码需具备哪些入口函数。</li>
 * </ul></p>
 */
@Service
public class StrategyService {
    /**
     * 脚本式入口集合：{@code qwesdk_script} 是唯一规范值，后两个是历史别名。
     *
     * <p>别名只作读入兼容——存量策略的 {@code parameters.strategyEntryPoint} 里存的可能是
     * 旧值，编辑/保存时要能通过校验。</p>
     */
    private static final java.util.Set<String> SCRIPT_ENTRY_POINTS =
            java.util.Set.of("qwesdk_script", "qwesdk_script_v1", "qwesdk_script_v2");

    private final StrategyRepository repository;

    public StrategyService(StrategyRepository repository) {
        this.repository = repository;
    }

    /** 分页查询当前用户的策略；页大小会被限制在 1..200。 */
    public StrategyPage list(String ownerId, int pageSize) {
        int boundedSize = Math.max(1, Math.min(pageSize, 200));
        return repository.findByOwner(ownerId, boundedSize);
    }

    /** 获取策略详情，先校验归属标识非空。 */
    public StrategyDetail get(String ownerId, String strategyId) {
        if (ownerId == null || ownerId.isBlank() || strategyId == null || strategyId.isBlank()) {
            throw new StrategyValidationException("策略标识不能为空");
        }
        return repository.findDetailByOwner(ownerId, strategyId);
    }

    /** 创建策略：校验通过后计算源码哈希并落库，再按用户选择的分类写入归属。 */
    public StrategyCreated create(String ownerId, CreateStrategyRequest request) {
        validate(ownerId, request);
        StrategyCreated created = repository.create(ownerId, request, sha256(request.code()));
        applyCategories(created.id(), request.categoryIds(), ownerId);
        return created;
    }

    /** 从指定模板版本派生出新策略。 */
    public StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId) {
        validate(ownerId, request);
        if (templateVersionId == null || templateVersionId.isBlank()) {
            throw new StrategyValidationException("模板版本标识不能为空");
        }
        return repository.createFromTemplate(ownerId, request, templateVersionId, sha256(request.code()));
    }

    /** 列出策略的历史版本。 */
    public StrategyVersionPage listVersions(String ownerId, String strategyId) {
        if (ownerId == null || ownerId.isBlank() || strategyId == null || strategyId.isBlank()) {
            throw new StrategyValidationException("策略标识不能为空");
        }
        return repository.findVersionsByOwner(ownerId, strategyId);
    }

    /** 更新策略（追加新版本）。更新请求按创建规则重新校验一遍；带分类时一并覆盖归属。 */
    public StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request) {
        validate(ownerId, new CreateStrategyRequest(
                request == null ? null : request.name(),
                request == null ? null : request.description(),
                request == null ? null : request.strategyType(),
                request == null ? null : request.code(),
                request == null ? null : request.parameters()));
        StrategyUpdated updated = repository.update(ownerId, strategyId, request, sha256(request.code()));
        // categoryIds 为 null 表示不改动分类；为空数组表示清空。
        if (request != null && request.categoryIds() != null) {
            applyCategories(strategyId, request.categoryIds(), ownerId);
        }
        return updated;
    }

    /**
     * 按用户选择覆盖策略分类归属。{@code categoryIds} 为 null 时不改动；空列表则清空。
     *
     * <p>只做归一化（去空白、去重），分类是否存在/可见由仓储层校验。调用方须已确认策略归属
     * {@code ownerId}（创建即归属本人；更新前仓储已按 owner 过滤）。</p>
     */
    private void applyCategories(String strategyId, List<String> categoryIds, String ownerId) {
        if (categoryIds == null) {
            return;
        }
        List<String> normalized = categoryIds.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        repository.replaceCategories(strategyId, normalized, ownerId);
    }

    /** 软删除策略。 */
    public void delete(String ownerId, String strategyId) {
        if (ownerId == null || ownerId.isBlank() || strategyId == null || strategyId.isBlank()) {
            throw new StrategyValidationException("策略标识不能为空");
        }
        repository.softDelete(ownerId, strategyId);
    }

    /** 创建/更新共用的集中式字段校验：非空、长度与规模上限。 */
    private void validate(String ownerId, CreateStrategyRequest request) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new StrategyValidationException("ownerId 不能为空");
        }
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new StrategyValidationException("策略名称不能为空");
        }
        if (request.name().length() > 160) {
            throw new StrategyValidationException("策略名称不能超过 160 个字符");
        }
        if (request.description() != null && request.description().length() > 2000) {
            throw new StrategyValidationException("策略描述不能超过 2000 个字符");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw new StrategyValidationException("策略代码不能为空");
        }
        validateEntryPoint(request);
        if (request.code().getBytes(StandardCharsets.UTF_8).length > 1_000_000) {
            throw new StrategyValidationException("策略代码不能超过 1 MB");
        }
        if (request.parameters() != null && request.parameters().size() > 200) {
            throw new StrategyValidationException("策略参数不能超过 200 个");
        }
    }

    /**
     * 按入口契约校验源码必须提供的入口函数。
     *
     * <p>入口取自 {@code parameters.strategyEntryPoint}，缺省为 {@code qwesdk_callback_v1}：
     * 回调式要求源码包含 {@code initialize(} 与 {@code handle_data(}；脚本式（唯一的
     * {@code qwesdk_script}，含历史别名 {@code qwesdk_script_v1}/{@code qwesdk_script_v2}）
     * 要求包含 {@code def main(runtime):}。</p>
     */
    private void validateEntryPoint(CreateStrategyRequest request) {
        Object configuredEntryPoint = request.parameters() == null
                ? null
                : request.parameters().get("strategyEntryPoint");
        String entryPoint = configuredEntryPoint == null
                ? "qwesdk_callback_v1"
                : configuredEntryPoint instanceof String value ? value : null;

        // 保存校验必须与 Worker 使用的版本化入口契约一致。
        if ("qwesdk_callback_v1".equals(entryPoint)) {
            if (!request.code().contains("initialize(") || !request.code().contains("handle_data(")) {
                throw new StrategyValidationException("策略源码必须提供 initialize 和 handle_data");
            }
            return;
        }
        if (SCRIPT_ENTRY_POINTS.contains(entryPoint)) {
            if (!request.code().contains("def main(runtime):")) {
                throw new StrategyValidationException("策略源码必须提供 main(runtime)");
            }
            return;
        }
        throw new StrategyValidationException("策略入口不受支持");
    }

    /** 计算源码的 SHA-256，返回带 {@code sha256:} 前缀的十六进制字符串。 */
    private String sha256(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }
}
