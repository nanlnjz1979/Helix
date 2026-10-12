package com.helix.quant.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 历史会话资金流水回填的一次性启动任务。
 *
 * <p>仅在 {@code helix.simulator.capital-backfill.enabled=true} 且 confirmation 等于
 * {@link #REQUIRED_CONFIRMATION} 时执行，把资金账户功能上线前创建的会话缺失的划拨/结算流水补齐。
 * 默认 {@code dry-run=true}，只打印差异不落库；核对无误后再显式关掉 dry-run 真正执行。
 * 执行完必须把开关关掉，否则每次启动都会重复扫描。</p>
 */
@Component
@ConditionalOnProperty(prefix = "helix.simulator.capital-backfill", name = "enabled", havingValue = "true")
public class SimulatorCapitalBackfillRunner implements ApplicationRunner {
    static final String REQUIRED_CONFIRMATION = "BACKFILL_CAPITAL_LEDGER";
    /** 枚举用户时的上限，避免一次性任务在异常数据上跑太久。 */
    static final int OWNER_SCAN_LIMIT = 500;

    private static final Logger log = LoggerFactory.getLogger(SimulatorCapitalBackfillRunner.class);

    private final SimulatorCapitalService capital;
    private final SimulatorSessionRepository sessions;
    private final boolean enabled;
    private final String confirmation;
    private final String userId;
    private final boolean dryRun;

    public SimulatorCapitalBackfillRunner(
            SimulatorCapitalService capital,
            SimulatorSessionRepository sessions,
            @Value("${helix.simulator.capital-backfill.enabled:false}") boolean enabled,
            @Value("${helix.simulator.capital-backfill.confirmation:}") String confirmation,
            @Value("${helix.simulator.capital-backfill.user-id:}") String userId,
            @Value("${helix.simulator.capital-backfill.dry-run:true}") boolean dryRun) {
        this.capital = capital;
        this.sessions = sessions;
        this.enabled = enabled;
        this.confirmation = confirmation;
        this.userId = userId;
        this.dryRun = dryRun;
    }

    /** 启动时执行一次回填；未启用则不动作；确认值不符直接抛错，避免静默跳过。 */
    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        if (!REQUIRED_CONFIRMATION.equals(confirmation)) {
            throw new IllegalStateException("资金流水回填需要正确的确认值");
        }
        List<String> owners = userId == null || userId.isBlank()
                ? sessions.listOwnerIds(OWNER_SCAN_LIMIT)
                : List.of(userId);
        log.info("资金流水回填开始：dryRun={}，待处理用户 {} 个", dryRun, owners.size());
        for (String owner : owners) {
            report(owner, capital.backfillLedger(owner, dryRun));
        }
        log.info("资金流水回填结束（dryRun={}）", dryRun);
    }

    private void report(String owner, SimulatorCapitalBackfillResult result) {
        log.info("用户 {}：补划拨 {} 笔 / {}，补结算 {} 笔 / {}，可用余额 {} → {}，已实现盈亏 {} → {}",
                owner, result.allocatedCount(), result.allocatedTotal().toPlainString(),
                result.settledCount(), result.settledTotal().toPlainString(),
                result.cashBalanceBefore().toPlainString(), result.cashBalanceAfter().toPlainString(),
                result.realizedPnlBefore().toPlainString(), result.realizedPnlAfter().toPlainString());
        for (SimulatorCapitalBackfillResult.Entry entry : result.entries()) {
            log.info("  {} {} 金额 {} → 余额 {}", entry.entryType(), entry.sessionId(),
                    entry.amount().toPlainString(), entry.cashBalanceAfter().toPlainString());
        }
    }
}
