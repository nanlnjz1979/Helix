package com.helix.quant.category;

import com.helix.quant.system.Ids;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 策略分类服务：承担全部业务规则，仓库只负责存取。
 *
 * <p>规则集中在这里而不是分散到控制器/仓库，是因为它们互相牵连：父级合法性、成环、同级重名三者
 * 都要先读一次现有层级才能判断，放一起才看得清。规则如下——</p>
 * <ul>
 *   <li>名称必填、去空白、长度 ≤ 120；同一父级下不重名（大小写不敏感）。</li>
 *   <li>父级必须存在；更新的父级不能是自身或自身的后代（否则成环）。</li>
 *   <li>仍有子类别的分类不允许删除——级联删子树太容易误伤，宁可让操作者先处理子级。</li>
 *   <li>可见性只接受 {@code public} / {@code private}，缺省 public。</li>
 * </ul>
 */
@Service
public class StrategyCategoryService {
    /** 名称长度上限，与建表时的 VARCHAR(120) 对齐。 */
    private static final int MAX_NAME_LENGTH = 120;
    /** 描述长度上限。 */
    private static final int MAX_DESCRIPTION_LENGTH = 2000;
    /** 单个标签长度上限，与建表时的 VARCHAR(60) 对齐。 */
    private static final int MAX_TAG_LENGTH = 60;
    /** 单个分类的标签数量上限，防止把标签当备注用。 */
    private static final int MAX_TAGS = 20;
    /** 策略搜索单次返回上限。 */
    private static final int MAX_STRATEGY_SEARCH = 50;
    private static final String DEFAULT_VISIBILITY = "public";

    private final StrategyCategoryRepository repository;

    public StrategyCategoryService(StrategyCategoryRepository repository) {
        this.repository = repository;
    }

    /** 列表页数据：扁平类别 + 标签全集。 */
    public StrategyCategoryList list() {
        return new StrategyCategoryList(repository.findAll(), repository.findTags());
    }

    /**
     * 面向普通用户的可见分类：只返回 {@code public} 的分类。
     *
     * <p>可见性目前不启用（一律 public，见《Helix策略类型统一方案》§6-3），这里仍按字段过滤，
     * 以便将来真有 private 分类时用户端不会误见。标签从可见项现算，避免带出 private 分类的标签。</p>
     */
    public StrategyCategoryList listVisible() {
        List<StrategyCategory> visible = repository.findAll().stream()
                .filter(category -> DEFAULT_VISIBILITY.equals(category.visibility()))
                .toList();
        List<String> tags = visible.stream()
                .flatMap(category -> category.tags().stream())
                .distinct()
                .sorted()
                .toList();
        return new StrategyCategoryList(visible, tags);
    }

    /**
     * 统计口径：{@code totalStrategies} 是去重后的策略数，{@code averageStrategiesPerCategory}
     * 用关联行数除以类别数——同一个策略挂两个类别时，前者算一个、后者算两次，两个数各有各的用处。
     */
    public StrategyCategoryStatistics statistics() {
        long categories = repository.countCategories();
        long assignments = repository.countAssignments();
        double average = categories > 0 ? (double) assignments / categories : 0d;
        return new StrategyCategoryStatistics(
                categories, repository.countDistinctAssignedStrategies(), average, repository.distribution());
    }

    public StrategyCategory get(String id) {
        return repository.findById(id).orElseThrow(() -> new StrategyCategoryNotFoundException(id));
    }

    /** 新建分类；返回落库后的完整视图。 */
    @Transactional
    public StrategyCategory create(StrategyCategoryRequests.Upsert request) {
        String name = requireName(request);
        String parentId = normalizeParentId(request.parentId());
        requireParentExists(parentId);
        requireSiblingNameFree(parentId, name, null);

        String id = Ids.generate("sc_");
        repository.insert(id, name, normalizeDescription(request.description()), parentId,
                normalizeVisibility(request.visibility()), normalizeSortOrder(request.sortOrder()));
        repository.replaceTags(id, normalizeTags(request.tags()));
        return get(id);
    }

    /** 整体替换分类内容（不做局部 patch）。 */
    @Transactional
    public StrategyCategory update(String id, StrategyCategoryRequests.Upsert request) {
        get(id);   // 不存在直接 404，避免更新影响 0 行还返回成功
        String name = requireName(request);
        String parentId = normalizeParentId(request.parentId());
        requireParentExists(parentId);
        requireNoCycle(id, parentId);
        requireSiblingNameFree(parentId, name, id);

        repository.update(id, name, normalizeDescription(request.description()), parentId,
                normalizeVisibility(request.visibility()), normalizeSortOrder(request.sortOrder()));
        repository.replaceTags(id, normalizeTags(request.tags()));
        return get(id);
    }

    /** 删除分类；仍有子类别时拒绝。关联的策略不会被删除，只是不再属于该分类。 */
    @Transactional
    public void delete(String id) {
        get(id);
        long children = repository.countChildren(id);
        if (children > 0) {
            throw new StrategyCategoryConflictException(
                    "该分类下还有 " + children + " 个子分类，请先删除或移走子分类");
        }
        repository.delete(id);
    }

    /** 某分类直接关联的策略。 */
    public List<StrategyOption> strategies(String categoryId) {
        get(categoryId);
        return repository.findStrategiesInCategory(categoryId);
    }

    /** 把若干策略归入该分类；已归入的忽略。 */
    @Transactional
    public List<StrategyOption> assign(String categoryId, StrategyCategoryRequests.AssignStrategies request,
                                       String actorId) {
        get(categoryId);
        List<String> ids = request.strategyIds().stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            throw new StrategyCategoryValidationException("请至少选择一个策略");
        }
        try {
            repository.assign(categoryId, ids, actorId);
        } catch (DataIntegrityViolationException exception) {
            // 外键失败几乎只会是策略 id 不存在；直接说清楚，别把 500 抛给管理员
            throw new StrategyCategoryValidationException("有策略不存在或已被删除，请刷新后重试");
        }
        return repository.findStrategiesInCategory(categoryId);
    }

    /** 解除一条策略与该分类的关联。 */
    @Transactional
    public void unassign(String categoryId, String strategyId) {
        get(categoryId);
        repository.unassign(categoryId, strategyId);
    }

    /** 策略选择器：按名称模糊搜索；limit 夹到 1~50。 */
    public List<StrategyOption> searchStrategies(String query, int limit) {
        int size = limit < 1 ? MAX_STRATEGY_SEARCH : Math.min(limit, MAX_STRATEGY_SEARCH);
        return repository.searchStrategies(query == null ? "" : query.trim(), size);
    }

    private String requireName(StrategyCategoryRequests.Upsert request) {
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty()) {
            throw new StrategyCategoryValidationException("分类名称不能为空");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new StrategyCategoryValidationException("分类名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        return name;
    }

    private String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String trimmed = description.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new StrategyCategoryValidationException("分类描述不能超过 " + MAX_DESCRIPTION_LENGTH + " 个字符");
        }
        return trimmed;
    }

    private String normalizeParentId(String parentId) {
        if (parentId == null) {
            return null;
        }
        String trimmed = parentId.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizeVisibility(String visibility) {
        if (visibility == null || visibility.isBlank()) {
            return DEFAULT_VISIBILITY;
        }
        String value = visibility.trim().toLowerCase();
        if (!"public".equals(value) && !"private".equals(value)) {
            throw new StrategyCategoryValidationException("可见性只能是 public 或 private");
        }
        return value;
    }

    private int normalizeSortOrder(Integer sortOrder) {
        return sortOrder == null ? 0 : sortOrder;
    }

    /** 标签去空白、按大小写不敏感去重（保留首次出现的大小写）、过滤空串并限长限量。 */
    private List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String raw : tags) {
            if (raw == null) {
                continue;
            }
            String tag = raw.trim();
            if (tag.isEmpty()) {
                continue;
            }
            if (tag.length() > MAX_TAG_LENGTH) {
                throw new StrategyCategoryValidationException("单个标签不能超过 " + MAX_TAG_LENGTH + " 个字符");
            }
            unique.putIfAbsent(tag.toLowerCase(), tag);
        }
        if (unique.size() > MAX_TAGS) {
            throw new StrategyCategoryValidationException("标签数量不能超过 " + MAX_TAGS + " 个");
        }
        return new ArrayList<>(unique.values());
    }

    private void requireParentExists(String parentId) {
        if (parentId != null && repository.findById(parentId).isEmpty()) {
            throw new StrategyCategoryConflictException("父分类不存在：" + parentId);
        }
    }

    /** 把 parentId 设为自身或自身的后代都会成环；祖先链里出现自己即为环。 */
    private void requireNoCycle(String categoryId, String parentId) {
        if (parentId == null) {
            return;
        }
        if (repository.findSelfAndAncestorIds(parentId).contains(categoryId)) {
            throw new StrategyCategoryConflictException("不能把分类移动到它自己或它的子分类下");
        }
    }

    private void requireSiblingNameFree(String parentId, String name, String excludeId) {
        if (repository.existsSiblingName(parentId, name, excludeId)) {
            throw new StrategyCategoryConflictException("同级下已存在同名分类：" + name);
        }
    }
}
