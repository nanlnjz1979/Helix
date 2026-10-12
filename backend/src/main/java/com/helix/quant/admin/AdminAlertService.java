package com.helix.quant.admin;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理员告警服务：复用 {@link AdminOverviewService} 的总览数据，按阈值派生告警。
 *
 * <p>规则：outbox 发布失败/积分未对账 → critical；结果持久化失败/结果质量告警 → warning；
 * 依赖服务心跳 UNKNOWN → info（明确不得将 UNKNOWN 当作 UP）。阈值当前均为 {@code >0}。
 */
@Service
public class AdminAlertService {
    private final AdminOverviewService overviewService;

    public AdminAlertService(AdminOverviewService overviewService) {
        this.overviewService = overviewService;
    }

    /** 生成告警快照：先取总览，再按阈值逐项派生告警并统计各严重级别数量。 */
    public AdminAlert get() {
        AdminOverview overview = overviewService.get();
        List<AdminAlert.Item> alerts = new ArrayList<>();
        if (overview.outbox().failed() > 0) {
            alerts.add(new AdminAlert.Item("OUTBOX_PUBLISH_FAILED", "critical", "Outbox 发布失败",
                    overview.outbox().failed() + " 条事件发布失败，需要检查发布器和下游可用性。", "outbox",
                    "查看失败事件与发布器日志，确认重试和幂等状态。"));
        }
        if (overview.settlement().unreconciledRuns() > 0) {
            alerts.add(new AdminAlert.Item("POINTS_SETTLEMENT_UNRECONCILED", "critical", "积分结算未对账",
                    overview.settlement().unreconciledRuns() + " 个终态回测尚未完成积分结算对账。", "settlement",
                    "核对运行终态、账本和结算记录，不要直接修改余额。"));
        }
        if (overview.quality().failedResultsLast24h() > 0) {
            alerts.add(new AdminAlert.Item("RESULT_PERSISTENCE_FAILED", "warning", "结果持久化失败",
                    "近 24 小时有 " + overview.quality().failedResultsLast24h() + " 个结果未成功持久化。", "results",
                    "检查结果校验、对象存储和结果写入链路。"));
        }
        if (overview.quality().warningResultsLast24h() > 0) {
            alerts.add(new AdminAlert.Item("RESULT_QUALITY_WARNING", "warning", "结果质量告警",
                    "近 24 小时有 " + overview.quality().warningResultsLast24h() + " 个结果包含质量告警。", "quality",
                    "打开对应回测的质量详情，确认数据覆盖和偏差告警。"));
        }
        // 只对「已接入心跳但这次拿不到状态」的服务告警；从未接入的（qwe-worker）一直是 UNKNOWN，
        // 据此告警会变成一条永远消不掉的提示，反而让真告警被忽略。
        long unknownServices = overview.services().stream()
                .filter(service -> service.instrumented() && "UNKNOWN".equals(service.status()))
                .count();
        if (unknownServices > 0) {
            alerts.add(new AdminAlert.Item("DEPENDENCY_HEARTBEAT_UNKNOWN", "info", "依赖服务心跳异常",
                    unknownServices + " 个已接入心跳的依赖服务当前无法提供状态。", "services",
                    "检查 Gateway/Worker 的可用性与探测链路，不要将 UNKNOWN 当作 UP。"));
        }
        int critical = (int) alerts.stream().filter(item -> "critical".equals(item.severity())).count();
        int warning = (int) alerts.stream().filter(item -> "warning".equals(item.severity())).count();
        int info = (int) alerts.stream().filter(item -> "info".equals(item.severity())).count();
        return new AdminAlert(overview.generatedAt(), new AdminAlert.Summary(critical, warning, info), alerts);
    }
}
