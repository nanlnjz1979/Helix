package com.helix.quant.category;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 策略分类服务：业务规则。
 *
 * <p>这些规则（同级重名、父级成环、有子级不可删、标签归一化）是整块功能里最容易出错、
 * 也最难从页面上看出来的部分，所以用一个内存仓库把每条规则单独钉住。</p>
 */
class StrategyCategoryServiceTest {

    @Test
    void trimsNameAndRejectsBlankOrOverlongNames() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);

        StrategyCategory created = service.create(new StrategyCategoryRequests.Upsert("  动量策略  ", null, null, null, null, null));
        assertEquals("动量策略", created.name());

        assertThrows(StrategyCategoryValidationException.class,
                () -> service.create(new StrategyCategoryRequests.Upsert("   ", null, null, null, null, null)));
        assertThrows(StrategyCategoryValidationException.class,
                () -> service.create(new StrategyCategoryRequests.Upsert("x".repeat(121), null, null, null, null, null)));
    }

    @Test
    void rejectsDuplicateNameUnderTheSameParentButAllowsItElsewhere() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory parentA = service.create(new StrategyCategoryRequests.Upsert("A", null, null, null, null, null));
        StrategyCategory parentB = service.create(new StrategyCategoryRequests.Upsert("B", null, null, null, null, null));

        service.create(new StrategyCategoryRequests.Upsert("动量", null, parentA.id(), null, null, null));
        assertThrows(StrategyCategoryConflictException.class,
                () -> service.create(new StrategyCategoryRequests.Upsert("动量", null, parentA.id(), null, null, null)));
        // 换个父级可以重名
        StrategyCategory other = service.create(new StrategyCategoryRequests.Upsert("动量", null, parentB.id(), null, null, null));
        assertEquals("动量", other.name());
    }

    @Test
    void rejectsUnknownParent() {
        StrategyCategoryService service = new StrategyCategoryService(new StubRepository());
        assertThrows(StrategyCategoryConflictException.class,
                () -> service.create(new StrategyCategoryRequests.Upsert("孤儿", null, "sc_missing", null, null, null)));
    }

    @Test
    void refusesToMoveACategoryUnderItselfOrItsDescendant() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory root = service.create(new StrategyCategoryRequests.Upsert("根", null, null, null, null, null));
        StrategyCategory child = service.create(new StrategyCategoryRequests.Upsert("子", null, root.id(), null, null, null));

        // 挂到自己下面
        assertThrows(StrategyCategoryConflictException.class,
                () -> service.update(root.id(), new StrategyCategoryRequests.Upsert("根", null, root.id(), null, null, null)));
        // 挂到自己的后代下面
        assertThrows(StrategyCategoryConflictException.class,
                () -> service.update(root.id(), new StrategyCategoryRequests.Upsert("根", null, child.id(), null, null, null)));
    }

    @Test
    void allowsMovingACategoryUnderAnAncestorSkippingALevel() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory root = service.create(new StrategyCategoryRequests.Upsert("根", null, null, null, null, null));
        StrategyCategory mid = service.create(new StrategyCategoryRequests.Upsert("中", null, root.id(), null, null, null));
        StrategyCategory leaf = service.create(new StrategyCategoryRequests.Upsert("叶", null, mid.id(), null, null, null));

        // 叶 → 直接挂到根（跳过中间层）不是环，必须放行
        StrategyCategory moved = service.update(leaf.id(),
                new StrategyCategoryRequests.Upsert("叶", null, root.id(), null, null, null));
        assertEquals(root.id(), moved.parentId());
    }

    @Test
    void refusesToDeleteACategoryThatStillHasChildren() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory root = service.create(new StrategyCategoryRequests.Upsert("根", null, null, null, null, null));
        service.create(new StrategyCategoryRequests.Upsert("子", null, root.id(), null, null, null));

        assertThrows(StrategyCategoryConflictException.class, () -> service.delete(root.id()));
    }

    @Test
    void normalizesTagsDeduplicatingCaseInsensitivelyAndDroppingBlanks() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);

        StrategyCategory created = service.create(new StrategyCategoryRequests.Upsert(
                "带标签", null, null, null, null, List.of(" 动量 ", "动量", "ALPHA", "alpha", "", "  ")));

        assertEquals(List.of("动量", "ALPHA"), created.tags(), "应去空白、按大小写不敏感去重、保留首次出现的大小写");
    }

    @Test
    void rejectsUnknownVisibilityAndDefaultsToPublic() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);

        assertEquals("public", service.create(new StrategyCategoryRequests.Upsert("默认", null, null, null, null, null)).visibility());
        assertEquals("private", service.create(new StrategyCategoryRequests.Upsert("私有", null, null, "private", null, null)).visibility());
        assertThrows(StrategyCategoryValidationException.class,
                () -> service.create(new StrategyCategoryRequests.Upsert("怪", null, null, "secret", null, null)));
    }

    @Test
    void listVisibleReturnsOnlyPublicCategories() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        service.create(new StrategyCategoryRequests.Upsert("公开A", null, null, "public", null, null));
        service.create(new StrategyCategoryRequests.Upsert("私有B", null, null, "private", null, null));
        service.create(new StrategyCategoryRequests.Upsert("默认C", null, null, null, null, null));

        StrategyCategoryList visible = service.listVisible();

        assertEquals(List.of("公开A", "默认C"),
                visible.items().stream().map(StrategyCategory::name).toList(), "只返回 public 分类");
    }

    @Test
    void statisticsDivideAssignmentsByCategoryCountNotDistinctStrategies() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        service.create(new StrategyCategoryRequests.Upsert("A", null, null, null, null, null));
        service.create(new StrategyCategoryRequests.Upsert("B", null, null, null, null, null));
        // 2 个类别、3 条关联、2 个去重策略
        repository.categories = 2;
        repository.assignments = 3;
        repository.distinctStrategies = 2;

        StrategyCategoryStatistics statistics = service.statistics();

        assertEquals(2L, statistics.totalCategories());
        assertEquals(2L, statistics.totalStrategies(), "关联策略总数按去重算");
        assertEquals(1.5d, statistics.averageStrategiesPerCategory(), 0.0001d, "平均按关联行数除以类别数");
    }

    @Test
    void statisticsAverageIsZeroWithoutCategories() {
        StubRepository repository = new StubRepository();
        repository.categories = 0;
        repository.assignments = 5;

        assertEquals(0d, new StrategyCategoryService(repository).statistics().averageStrategiesPerCategory(), 0.0001d);
    }

    @Test
    void assignRejectsAnEmptySelection() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory category = service.create(new StrategyCategoryRequests.Upsert("A", null, null, null, null, null));

        assertThrows(StrategyCategoryValidationException.class,
                () -> service.assign(category.id(), new StrategyCategoryRequests.AssignStrategies(List.of()), "usr_1"));
    }

    @Test
    void assignDeduplicatesAndIgnoresBlankStrategyIds() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);
        StrategyCategory category = service.create(new StrategyCategoryRequests.Upsert("A", null, null, null, null, null));

        service.assign(category.id(), new StrategyCategoryRequests.AssignStrategies(
                List.of("st_1", "st_1", "  ", "st_2")), "usr_1");

        assertEquals(List.of("st_1", "st_2"), repository.assigned);
    }

    @Test
    void searchClampsLimitToTheAllowedRange() {
        StubRepository repository = new StubRepository();
        StrategyCategoryService service = new StrategyCategoryService(repository);

        service.searchStrategies("动量", 0);
        assertEquals(50, repository.lastLimit, "0 应按上限处理，而不是「不返回」");
        service.searchStrategies("动量", 999);
        assertEquals(50, repository.lastLimit);
        service.searchStrategies("动量", 5);
        assertEquals(5, repository.lastLimit);
    }

    /** 内存仓库：只实现服务用到的那部分行为。 */
    private static final class StubRepository implements StrategyCategoryRepository {
        private static final OffsetDateTime NOW = OffsetDateTime.now(ZoneOffset.UTC);
        final Map<String, StrategyCategory> store = new LinkedHashMap<>();
        final Map<String, List<String>> tagStore = new LinkedHashMap<>();
        final List<String> assigned = new ArrayList<>();
        long categories;
        long assignments;
        long distinctStrategies;
        int lastLimit = -1;

        @Override
        public List<StrategyCategory> findAll() {
            return new ArrayList<>(store.values());
        }

        @Override
        public Optional<StrategyCategory> findById(String id) {
            StrategyCategory category = store.get(id);
            if (category == null) {
                return Optional.empty();
            }
            return Optional.of(new StrategyCategory(category.id(), category.name(), category.description(),
                    category.parentId(), null, category.visibility(), category.sortOrder(),
                    tagStore.getOrDefault(id, List.of()), category.strategyCount(), NOW, NOW));
        }

        @Override
        public List<String> findSelfAndAncestorIds(String id) {
            // 忠实模拟递归向上：沿 parentId 一路走到底
            List<String> values = new ArrayList<>();
            String current = id;
            int guard = 0;
            while (current != null && guard++ < 64) {
                values.add(current);
                StrategyCategory category = store.get(current);
                current = category == null ? null : category.parentId();
            }
            return values;
        }

        @Override
        public boolean existsSiblingName(String parentId, String name, String excludeId) {
            return store.values().stream().anyMatch(category ->
                    category.name().equalsIgnoreCase(name)
                            && java.util.Objects.equals(category.parentId(), parentId)
                            && !category.id().equals(excludeId));
        }

        @Override
        public long countChildren(String id) {
            return store.values().stream().filter(category -> id.equals(category.parentId())).count();
        }

        @Override
        public List<String> findTags() {
            return List.of();
        }

        @Override
        public List<StrategyOption> searchStrategies(String query, int limit) {
            lastLimit = limit;
            return List.of();
        }

        @Override
        public List<StrategyOption> findStrategiesInCategory(String categoryId) {
            return List.of();
        }

        @Override
        public void insert(String id, String name, String description, String parentId, String visibility, int sortOrder) {
            store.put(id, new StrategyCategory(id, name, description, parentId, null, visibility, sortOrder,
                    List.of(), 0L, NOW, NOW));
        }

        @Override
        public void update(String id, String name, String description, String parentId, String visibility, int sortOrder) {
            insert(id, name, description, parentId, visibility, sortOrder);
        }

        @Override
        public void replaceTags(String categoryId, List<String> tags) {
            tagStore.put(categoryId, List.copyOf(tags));
        }

        @Override
        public void delete(String id) {
            store.remove(id);
        }

        @Override
        public void assign(String categoryId, List<String> strategyIds, String actorId) {
            assigned.addAll(strategyIds);
        }

        @Override
        public void unassign(String categoryId, String strategyId) {
            assigned.remove(strategyId);
        }

        @Override
        public long countCategories() {
            return categories;
        }

        @Override
        public long countDistinctAssignedStrategies() {
            return distinctStrategies;
        }

        @Override
        public long countAssignments() {
            return assignments;
        }

        @Override
        public List<StrategyCategoryStatistics.Distribution> distribution() {
            return List.of();
        }
    }
}
