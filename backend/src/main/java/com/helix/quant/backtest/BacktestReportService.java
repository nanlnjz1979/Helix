package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * 回测报告服务。
 *
 * <p>仅对「成功」且结果已持久化的回测生成 HTML 报告；同一 run 重复生成时按 reportId
 * 覆盖更新（幂等）。报告内容与其 sha256 一并落库。</p>
 */
@Service
public class BacktestReportService {
    private final BacktestReportRepository reports;
    private final BacktestRunRepository runs;
    private final BacktestResultRepository results;

    public BacktestReportService(BacktestReportRepository reports, BacktestRunRepository runs,
                                 BacktestResultRepository results) {
        this.reports = reports;
        this.runs = runs;
        this.results = results;
    }

    /**
     * 生成（或覆盖刷新）回测报告。
     *
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     * @throws BacktestValidationException 结果未持久化，或回测/结果非成功态
     */
    @Transactional
    public BacktestReport generate(String runId, String ownerId) {
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        BacktestResult result = results.findByRunId(runId)
                .orElseThrow(() -> new BacktestValidationException("回测结果尚未持久化"));
        if (run.status() != BacktestRunStatus.SUCCEEDED || !"succeeded".equals(result.status())) {
            throw new BacktestValidationException("只有成功回测才能生成报告");
        }
        OffsetDateTime generatedAt = OffsetDateTime.now(ZoneOffset.UTC);
        String html = BacktestReportHtml.render(runId, result.summary(), generatedAt);
        Optional<BacktestReport> existing = reports.findByRunId(runId);
        if (existing.isPresent()) {
            BacktestReport previous = existing.get();
            BacktestReport report = new BacktestReport(previous.reportId(), runId, ownerId, "html",
                    BacktestReportStatus.READY, html, sha256(html), null, generatedAt);
            return reports.update(report);
        }
        BacktestReport report = new BacktestReport(Ids.generate("rp_"), runId, ownerId, "html",
                BacktestReportStatus.READY, html, sha256(html), null, generatedAt);
        return reports.insert(report);
    }

    /** 查询归属校验后的报告；不存在返回空。 */
    @Transactional(readOnly = true)
    public Optional<BacktestReport> getForOwner(String runId, String ownerId) {
        runs.findByIdForOwner(runId, ownerId).orElseThrow(() -> new BacktestNotFoundException(runId));
        return reports.findByRunId(runId);
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder("sha256:");
            for (byte item : digest) hex.append(String.format("%02x", item));
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("报告 checksum 生成失败", exception);
        }
    }
}
