package com.helix.quant.backtest;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Outbox 投递服务：定时（{@code helix.execution.outbox-poll-ms}，默认 1s）抢占待投递事件并交给
 * {@link ExecutionGatewayClient}。
 *
 * <p>分支处理：BACKTEST_CANCEL_REQUESTED 事件走取消；运行已处于 cancelling/cancelled 的提交事件
 * 直接按取消收敛；其余提交事件投递网关并推进到 queued。失败按 attempts 退避重试
 * （delay=min(300, 30*attempts) 秒），超过 maxAttempts 且未获网关受理则判定提交失败并清理。
 * 整个批次在一个事务内执行；提交日志/阶段写入失败不影响主流程。
 */
@Service
public class OutboxPublisherService {
    private final OutboxEventRepository repository;
    private final ExecutionGatewayClient gateway;
    private final BacktestRunRepository runs;
    private final BacktestSubmissionFailureService submissionFailures;
    private final BacktestEventRepository runLogs;
    private final int maxAttempts;

    @Autowired
    public OutboxPublisherService(OutboxEventRepository repository, ExecutionGatewayClient gateway,
                                  BacktestRunRepository runs,
                                  BacktestSubmissionFailureService submissionFailures,
                                  BacktestEventRepository runLogs) {
        this(repository, gateway, runs, submissionFailures, 5, runLogs);
    }

    OutboxPublisherService(OutboxEventRepository repository, ExecutionGatewayClient gateway,
                           BacktestRunRepository runs, int maxAttempts) {
        this(repository, gateway, runs, null, maxAttempts, null);
    }

    OutboxPublisherService(OutboxEventRepository repository, ExecutionGatewayClient gateway,
                           BacktestRunRepository runs, BacktestSubmissionFailureService submissionFailures,
                           int maxAttempts) {
        this(repository, gateway, runs, submissionFailures, maxAttempts, null);
    }

    OutboxPublisherService(OutboxEventRepository repository, ExecutionGatewayClient gateway,
                           BacktestRunRepository runs, BacktestSubmissionFailureService submissionFailures,
                           int maxAttempts, BacktestEventRepository runLogs) {
        this.repository = repository;
        this.gateway = gateway;
        this.runs = runs;
        this.submissionFailures = submissionFailures;
        this.maxAttempts = maxAttempts;
        this.runLogs = runLogs;
    }

    @Scheduled(fixedDelayString = "${helix.execution.outbox-poll-ms:1000}")
    @Transactional
    public void publishScheduled() {
        publishBatch(50);
    }

    /**
     * 处理一批待投递事件。
     *
     * @param limit 单批最多抢占的事件数
     * @return 本批成功投递（含按取消收敛）的事件数
     */
    @Transactional
    public int publishBatch(int limit) {
        int published = 0;
        for (OutboxEvent event : repository.claimPending(limit)) {
            if ("BACKTEST_CANCEL_REQUESTED".equals(event.eventType())) {
                try {
                    if (runs.findCeleryTaskId(event.aggregateId()).isPresent()) {
                        gateway.cancel(event.aggregateId());
                    } else if (submissionFailures != null) {
                        submissionFailures.cancel(event.aggregateId(), "cancelled_before_gateway_submission");
                    } else {
                        throw new IllegalStateException("取消服务尚未配置");
                    }
                    repository.markProcessed(event.eventId());
                    published++;
                } catch (RuntimeException exception) {
                    String error = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
                    repository.markRetry(event.eventId(), error, retryDelaySeconds(event.attempts()));
                }
                continue;
            }
            if (runs.findById(event.aggregateId())
                    .map(run -> run.status() == BacktestRunStatus.CANCELLING || run.status() == BacktestRunStatus.CANCELLED)
                    .orElse(false)) {
                if (submissionFailures != null) {
                    submissionFailures.cancel(event.aggregateId(), "cancelled_before_gateway_submission");
                    repository.markProcessed(event.eventId());
                    published++;
                    continue;
                }
                repository.markRetry(event.eventId(), "取消服务尚未配置", retryDelaySeconds(event.attempts()));
                continue;
            }
            ExecutionGatewaySubmission submission = null;
            try {
                noteSubmission(event.aggregateId(), "info", "正在提交回测，等待执行器接收");
                submission = gateway.publish(event);
                noteSubmission(event.aggregateId(), "info", "执行器已接收，等待开始回测");
                runs.markQueued(event.aggregateId(), submission);
                repository.markPublished(event.eventId(), submission);
                published++;
            } catch (RuntimeException exception) {
                String error = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
                if (event.attempts() >= maxAttempts && submission == null && submissionFailures != null) {
                    noteSubmission(event.aggregateId(), "error", "回测提交失败：" + abbreviate(error));
                    submissionFailures.fail(event.aggregateId(), error);
                    repository.markFailed(event.eventId(), error);
                } else {
                    int delay = retryDelaySeconds(event.attempts());
                    noteSubmission(event.aggregateId(), "warning",
                            "执行器暂时不可用，将在 " + delay + " 秒后重试：" + abbreviate(error));
                    repository.markRetry(event.eventId(), error, delay);
                }
            }
        }
        return published;
    }

    private int retryDelaySeconds(int attempts) {
        return Math.min(300, 30 * Math.max(1, attempts));
    }

    private void noteSubmission(String runId, String level, String message) {
        if (runLogs != null) {
            try {
                runLogs.upsertSubmissionLog(runId, level, message);
            } catch (RuntimeException ignored) {
                // 日志写失败不能挡住提交。
            }
        }
        if (!"error".equals(level)) {
            try {
                runs.noteActiveStage(runId, "submitting");
            } catch (RuntimeException ignored) {
                // 阶段提示写失败不能挡住提交。
            }
        }
    }

    private static String abbreviate(String error) {
        String text = error == null ? "" : error.replace('\n', ' ').trim();
        return text.length() <= 180 ? text : text.substring(0, 180);
    }
}
