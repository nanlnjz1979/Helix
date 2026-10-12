package com.helix.quant.category;

import java.util.List;
import java.util.Optional;

/**
 * 策略分类的读写端口。
 *
 * <p>只做数据存取与单表约束，不做业务规则（重名、成环、有子级不可删等）——那些在
 * {@link StrategyCategoryService} 里判断，这里只提供判断所需的查询。</p>
 */
public interface StrategyCategoryRepository {

    /** 全部类别（扁平），带父类别名、标签与直接关联的策略数；按 sort_order、name 排序。 */
    List<StrategyCategory> findAll();

    Optional<StrategyCategory> findById(String id);

    /** 返回该类别自身 + 全部祖先的 id（递归向上）；用于父级成环检测。 */
    List<String> findSelfAndAncestorIds(String id);

    /** 同一父级下是否已有同名类别（大小写不敏感）；excludeId 用于更新时排除自己。 */
    boolean existsSiblingName(String parentId, String name, String excludeId);

    /** 直接子类别数量。 */
    long countChildren(String id);

    /** 全部标签去重，按字母序。 */
    List<String> findTags();

    /** 按名称模糊搜索未删除的策略；query 为空返回最近更新的若干条。 */
    List<StrategyOption> searchStrategies(String query, int limit);

    /** 某类别直接关联的（未删除的）策略。 */
    List<StrategyOption> findStrategiesInCategory(String categoryId);

    void insert(String id, String name, String description, String parentId, String visibility, int sortOrder);

    void update(String id, String name, String description, String parentId, String visibility, int sortOrder);

    /** 整体替换该类别标签（先删后插）。 */
    void replaceTags(String categoryId, List<String> tags);

    /** 删除类别；标签与策略关联随外键级联删除。 */
    void delete(String id);

    /** 批量建立策略-类别关联；已存在的忽略。 */
    void assign(String categoryId, List<String> strategyIds, String actorId);

    /** 解除单条策略-类别关联。 */
    void unassign(String categoryId, String strategyId);

    long countCategories();

    /** 被归入任意类别的、未删除的策略数（去重）。 */
    long countDistinctAssignedStrategies();

    /** 策略-类别关联的总行数（未删除策略）；同一策略属多个类别会被多次计入。 */
    long countAssignments();

    /** 每个类别的直接关联策略数，仅含有策略的类别，按数量倒序。 */
    List<StrategyCategoryStatistics.Distribution> distribution();
}
