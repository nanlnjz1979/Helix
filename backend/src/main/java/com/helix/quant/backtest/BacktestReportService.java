package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class BacktestReportService {
    private final BacktestReportRepository reports;
    private final BacktestRunRepository runs;
    private final BacktestResultRepository results;
    private final ObjectMapper objectMapper;

    public BacktestReportService(BacktestReportRepository reports, BacktestRunRepository runs,
                                 BacktestResultRepository results, ObjectMapper objectMapper) {
        this.reports = reports;
        this.runs = runs;
        this.results = results;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public BacktestReport generate(String runId, String ownerId) {
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        Optional<BacktestReport> existing = reports.findByRunId(runId);
        if (existing.isPresent() && existing.get().status() == BacktestReportStatus.READY) return existing.get();
        BacktestResult result = results.findByRunId(runId)
                .orElseThrow(() -> new BacktestValidationException("回测结果尚未持久化"));
        if (run.status() != BacktestRunStatus.SUCCEEDED || !"succeeded".equals(result.status())) {
            throw new BacktestValidationException("只有成功回测才能生成报告");
        }
        String html = renderHtml(runId, result);
        BacktestReport report = new BacktestReport("rp_" + UUID.randomUUID(), runId, ownerId, "html",
                BacktestReportStatus.READY, html, sha256(html), null,
                OffsetDateTime.now(ZoneOffset.UTC));
        return reports.insert(report);
    }

    @Transactional(readOnly = true)
    public Optional<BacktestReport> getForOwner(String runId, String ownerId) {
        runs.findByIdForOwner(runId, ownerId).orElseThrow(() -> new BacktestNotFoundException(runId));
        return reports.findByRunId(runId);
    }

    private String renderHtml(String runId, BacktestResult result) {
        Map<String, Object> summary = result.summary() == null ? Map.of() : result.summary();
        StringBuilder html = new StringBuilder("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><title>回测报告 ")
                .append(escape(runId)).append("</title><style>body{font-family:Arial,sans-serif;margin:32px;color:#1f2937}table{border-collapse:collapse}td,th{padding:8px 12px;border:1px solid #d1d5db;text-align:left}</style></head><body>")
                .append("<h1>回测报告</h1><p>回测 ID：").append(escape(runId)).append("</p><table><thead><tr><th>指标</th><th>值</th></tr></thead><tbody>");
        summary.forEach((key, value) -> html.append("<tr><td>").append(escape(key)).append("</td><td>")
                .append(escape(formatValue(key, value))).append("</td></tr>"));
        return html.append("</tbody></table><p>报告基于已持久化的 Helix 结果生成。</p></body></html>").toString();
    }

    private String formatValue(String key, Object value) {
        if (value == null) return "--";
        if ((key.toLowerCase().contains("return") || key.toLowerCase().contains("drawdown")) && value instanceof Number number) {
            return String.format(java.util.Locale.ROOT, "%.2f%%", number.doubleValue() * 100);
        }
        try { return objectMapper.writeValueAsString(value); }
        catch (JsonProcessingException ignored) { return value.toString(); }
    }

    private String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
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
