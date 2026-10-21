package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 备份执行服务：{@code pg_dump} 落盘 → 结构校验 → 写 {@code backup_snapshots} → 保留期清理。
 *
 * <p>一次备份的生命周期：先插 RUNNING 行，成功后回填 SUCCEEDED 与校验状态；任一步失败回填 FAILED。
 * 校验用 {@code pg_restore --list} 能否解析 dump 判定（表里只存状态，不存哈希）。</p>
 */
@Service
public class BackupService {
    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

    private final BackupProperties properties;
    private final BackupTarget target;
    private final CommandRunner commands;
    private final BackupRepository repository;
    private final AdminBackupOverviewRepository overview;
    private final Clock clock;

    public BackupService(BackupProperties properties, BackupTarget target, CommandRunner commands,
                         BackupRepository repository, AdminBackupOverviewRepository overview, Clock clock) {
        this.properties = properties;
        this.target = target;
        this.commands = commands;
        this.repository = repository;
        this.overview = overview;
        this.clock = clock;
    }

    /** 执行一次备份。返回结果供调度器/测试断言；失败不抛异常（由调度器决定是否告警）。 */
    public BackupOutcome runBackup() {
        OffsetDateTime startedAt = OffsetDateTime.now(clock);
        String id = "bk_" + STAMP.format(startedAt) + "_" + UUID.randomUUID().toString().substring(0, 8);
        Path dir = Path.of(properties.dir());
        Path dump = dir.resolve(id + ".dump");
        try {
            Files.createDirectories(dir);
        } catch (IOException exception) {
            // 目录建不出来多半是默认路径 /var/backups/helix 在本机不可写，所以直接把出路写进消息里。
            return new BackupOutcome(id, false,
                    "无法创建备份目录 " + dir + "：" + exception.getMessage() + "；请把 HELIX_BACKUP_DIR 指向一个可写目录");
        }
        repository.insertRunningSnapshot(id, startedAt, "local:" + dir);

        CommandRunner.Result dumpResult;
        try {
            dumpResult = commands.run(dumpCommand(dump), passwordEnv(), properties.commandTimeout());
        } catch (CommandExecutionException exception) {
            repository.completeSnapshot(id, "FAILED", OffsetDateTime.now(clock), 0, "PENDING");
            return new BackupOutcome(id, false, exception.getMessage());
        }
        if (!dumpResult.succeeded()) {
            repository.completeSnapshot(id, "FAILED", OffsetDateTime.now(clock), 0, "PENDING");
            return new BackupOutcome(id, false, "pg_dump 退出码 " + dumpResult.exitCode() + "：" + tail(dumpResult.stderr()));
        }

        long size = sizeOf(dump);
        if (!verifyDump(dump)) {
            // 校验失败说明 dump 结构不可解析，真出事时恢复必然失败。这种情况不能记 SUCCEEDED：
            // 巡检、告警和恢复演练都以快照状态为准，记成功等于把坏备份当好备份，
            // 等真正需要恢复时才发现没有可用备份。
            repository.completeSnapshot(id, "FAILED", OffsetDateTime.now(clock), size, "FAILED");
            return new BackupOutcome(id, false,
                    "备份文件校验失败：pg_restore 无法解析 " + dump.getFileName() + "，已保留文件待排查");
        }
        repository.completeSnapshot(id, "SUCCEEDED", OffsetDateTime.now(clock), size, "VERIFIED");
        runPostBackupCommand();
        cleanupRetention();
        return new BackupOutcome(id, true, "备份成功");
    }

    private List<String> dumpCommand(Path dump) {
        return List.of(properties.pgDump(), "-h", target.host(), "-p", target.port(), "-d", target.database(),
                "-U", target.username(), "-Fc", "-f", dump.toString());
    }

    /** 校验：dump 能被 {@code pg_restore --list} 解析即视为结构完整。 */
    private boolean verifyDump(Path dump) {
        try {
            return commands.run(List.of(properties.pgRestore(), "--list", dump.toString()),
                    passwordEnv(), properties.commandTimeout()).succeeded();
        } catch (CommandExecutionException exception) {
            return false;
        }
    }

    /** 备份成功后的可选外传命令（如 rsync）；失败只记日志，不影响备份结论。 */
    private void runPostBackupCommand() {
        String command = properties.postBackupCommand();
        if (command == null || command.isBlank()) {
            return;
        }
        try {
            CommandRunner.Result result = commands.run(List.of("sh", "-c", command), Map.of(), properties.commandTimeout());
            if (!result.succeeded()) {
                log.warn("备份后置命令失败：{}", tail(result.stderr()));
            }
        } catch (RuntimeException exception) {
            log.warn("备份后置命令异常：{}", exception.getMessage());
        }
    }

    /** 按 backup_policies.retention_days 清理过期备份文件与记录。 */
    private void cleanupRetention() {
        int retentionDays = retentionDays();
        if (retentionDays <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minusDays(retentionDays);
        Path dir = Path.of(properties.dir());
        for (String oldId : repository.snapshotIdsOlderThan(cutoff)) {
            try {
                Files.deleteIfExists(dir.resolve(oldId + ".dump"));
            } catch (IOException exception) {
                log.warn("删除过期备份文件失败 {}：{}", oldId, exception.getMessage());
            }
            repository.deleteSnapshot(oldId);
        }
    }

    private int retentionDays() {
        try {
            return overview.load(OffsetDateTime.now(clock)).retentionDays();
        } catch (RuntimeException exception) {
            log.warn("读取备份保留期失败，跳过清理：{}", exception.getMessage());
            return 0;
        }
    }

    private Map<String, String> passwordEnv() {
        return Map.of("PGPASSWORD", target.password());
    }

    private long sizeOf(Path dump) {
        try {
            return Files.size(dump);
        } catch (IOException exception) {
            return 0L;
        }
    }

    private String tail(String value) {
        if (value == null) return "";
        String trimmed = value.strip();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(trimmed.length() - 300);
    }

    /** 一次备份的结果。 */
    public record BackupOutcome(String id, boolean succeeded, String message) { }
}
