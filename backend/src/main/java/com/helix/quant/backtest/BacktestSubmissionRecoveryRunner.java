package com.helix.quant.backtest;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 历史提交失败恢复的一次性启动任务：仅在 {@code helix.backtest.submission-recovery.enabled=true}
 * 且 confirmation 等于 {@link #REQUIRED_CONFIRMATION} 时执行，把僵尸运行批量收敛为 failed。
 * 要求显式确认值以防误触发。
 */
@Component
@ConditionalOnProperty(prefix = "helix.backtest.submission-recovery", name = "enabled", havingValue = "true")
public class BacktestSubmissionRecoveryRunner implements ApplicationRunner {
    static final String REQUIRED_CONFIRMATION = "RECOVER_FAILED_SUBMISSIONS";

    private final BacktestSubmissionRecoveryRepository repository;
    private final BacktestSubmissionFailureService failures;
    private final boolean enabled;
    private final String confirmation;
    private final int maxRuns;

    public BacktestSubmissionRecoveryRunner(
            BacktestSubmissionRecoveryRepository repository,
            BacktestSubmissionFailureService failures,
            @Value("${helix.backtest.submission-recovery.enabled:false}") boolean enabled,
            @Value("${helix.backtest.submission-recovery.confirmation:}") String confirmation,
            @Value("${helix.backtest.submission-recovery.max-runs:100}") int maxRuns) {
        this.repository = repository;
        this.failures = failures;
        this.enabled = enabled;
        this.confirmation = confirmation;
        this.maxRuns = maxRuns;
    }

    /** 启动时执行一次恢复；未启用则不动作；确认值不符直接抛错，避免静默跳过。 */
    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        if (!REQUIRED_CONFIRMATION.equals(confirmation)) {
            throw new IllegalStateException("历史回测提交失败恢复需要正确的确认值");
        }
        List<String> runIds = repository.findEligibleRunIds(maxRuns);
        for (String runId : runIds) failures.fail(runId, "historical_submission_failure_recovery");
    }
}
