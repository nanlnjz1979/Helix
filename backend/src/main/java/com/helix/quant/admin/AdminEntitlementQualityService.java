package com.helix.quant.admin;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 授权质量总览服务：将聚合值映射为展示模型，并按阈值派生问题。
 *
 * <p>问题规则：active 类别缺策略/用户无有效类别 → critical；存在已停用类别、例外即将到期、分配已过期 → warning。
 * 两个构造重载用于生产装配与测试（可注入固定 {@link Clock}）。
 */
@Service
public class AdminEntitlementQualityService {
    private final AdminEntitlementQualityRepository repository;
    private final Clock clock;

    @Autowired
    public AdminEntitlementQualityService(AdminEntitlementQualityRepository repository) {
        this(repository, Clock.systemUTC());
    }

    AdminEntitlementQualityService(AdminEntitlementQualityRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 以当前时钟时间生成授权质量快照。 */
    public AdminEntitlementQuality get() {
        return get(OffsetDateTime.now(clock));
    }

    /** 以指定基准时间生成快照（包级可见，供测试固定时间）。 */
    AdminEntitlementQuality get(OffsetDateTime now) {
        AdminEntitlementQualityRepository.Aggregates a = repository.load();
        List<AdminEntitlementQuality.Issue> issues = new ArrayList<>();
        if (a.categoriesMissingPolicy() > 0) {
            issues.add(new AdminEntitlementQuality.Issue("ACTIVE_CATEGORY_WITHOUT_POLICY", "critical",
                    a.categoriesMissingPolicy(), "有效人员类别缺少当前策略版本，不能安全计算新任务权益。"));
        }
        if (a.disabledCategories() > 0) {
            issues.add(new AdminEntitlementQuality.Issue("DISABLED_CATEGORY_REMAINS", "warning",
                    a.disabledCategories(), "存在已停用人员类别，请确认历史用户已有替代类别。"));
        }
        if (a.expiringOverrides() > 0) {
            issues.add(new AdminEntitlementQuality.Issue("OVERRIDE_EXPIRING_SOON", "warning",
                    a.expiringOverrides(), "有临时权益例外将在未来 7 天到期。"));
        }
        if (a.expiredAssignments() > 0) {
            issues.add(new AdminEntitlementQuality.Issue("EXPIRED_CATEGORY_ASSIGNMENT", "warning",
                    a.expiredAssignments(), "存在已到期的人员类别分配记录，需要确认用户是否应重新归类。"));
        }
        if (a.usersWithoutActiveCategory() > 0) {
            issues.add(new AdminEntitlementQuality.Issue("USER_WITHOUT_ACTIVE_CATEGORY", "critical",
                    a.usersWithoutActiveCategory(), "存在没有有效人员类别的用户，新任务可能无法获得明确权益。"));
        }
        return new AdminEntitlementQuality(now,
                new AdminEntitlementQuality.Categories(a.activeCategories(), a.draftCategories(),
                        a.disabledCategories(), a.categoriesMissingPolicy()),
                new AdminEntitlementQuality.Assignments(
                        a.activeAssignments(),
                        a.expiredAssignments(), a.usersWithoutActiveCategory()),
                new AdminEntitlementQuality.Overrides(a.activeOverrides(), a.expiringOverrides()), issues);
    }
}
