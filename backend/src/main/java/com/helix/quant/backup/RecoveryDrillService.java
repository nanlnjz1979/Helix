package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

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
 * 恢复演练：把最近一次成功备份恢复到**临时库**并抽查，实测 RTO，写 {@code backup_recovery_drills}。
 *
 * <p>绝不触碰生产库——临时库名固定为 {@code helix_restore_verify}，用完即删。演练与人工恢复共用同一套
 * pg_restore 命令，避免"演练能过、真恢复不会"。</p>
 */
@Service
public class RecoveryDrillService {
    private static final Logger log = LoggerFactory.getLogger(RecoveryDrillService.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);
    private static final String VERIFY_DATABASE = "helix_restore_verify";

    private final BackupProperties properties;
    private final BackupTarget target;
    private final CommandRunner commands;
    private final BackupRepository repository;
    private final AdminBackupOverviewRepository overview;
    private final Clock clock;

    public RecoveryDrillService(BackupProperties properties, BackupTarget target, CommandRunner commands,
                                BackupRepository repository, AdminBackupOverviewRepository overview, Clock clock) {
        this.properties = properties;
        this.target = target;
        this.commands = commands;
        this.repository = repository;
        this.overview = overview;
        this.clock = clock;
    }

    /** 执行一次恢复演练。 */
    public String runDrill() {
        OffsetDateTime start = OffsetDateTime.now(clock);
        String id = "drill_" + STAMP.format(start) + "_" + UUID.randomUUID().toString().substring(0, 8);
        Path dump = latestSuccessfulDump();
        if (dump == null) {
            repository.insertRecoveryDrill(id, OffsetDateTime.now(clock), "FAILED", null, "没有可用的成功备份");
            return "FAILED";
        }
        try {
            psql("postgres", "DROP DATABASE IF EXISTS " + VERIFY_DATABASE);
            psql("postgres", "CREATE DATABASE " + VERIFY_DATABASE);
            CommandRunner.Result restore = commands.run(List.of(properties.pgRestore(), "-h", target.host(), "-p",
                    target.port(), "-U", target.username(), "-d", VERIFY_DATABASE, dump.toString()),
                    passwordEnv(), properties.commandTimeout());
            if (!restore.succeeded()) {
                finish(id, start, "FAILED", "pg_restore 退出码 " + restore.exitCode());
                return "FAILED";
            }
            CommandRunner.Result probe = psql(VERIFY_DATABASE, "SELECT COUNT(*) FROM strategies");
            boolean passed = probe.succeeded() && !probe.stdout().isBlank();
            finish(id, start, passed ? "PASSED" : "FAILED", passed ? "恢复演练通过" : "抽查关键表失败");
            return passed ? "PASSED" : "FAILED";
        } catch (RuntimeException exception) {
            finish(id, start, "FAILED", exception.getMessage());
            return "FAILED";
        } finally {
            try {
                psql("postgres", "DROP DATABASE IF EXISTS " + VERIFY_DATABASE);
            } catch (RuntimeException exception) {
                log.warn("清理演练临时库失败：{}", exception.getMessage());
            }
        }
    }

    private void finish(String id, OffsetDateTime start, String status, String message) {
        OffsetDateTime completedAt = OffsetDateTime.now(clock);
        int rtoMinutes = (int) Math.max(0, Duration.between(start, completedAt).toMinutes());
        repository.insertRecoveryDrill(id, completedAt, status, rtoMinutes, message);
    }

    /** 从总览里找最近一条 SUCCEEDED 快照，返回其 dump 文件路径；没有则 null。 */
    private Path latestSuccessfulDump() {
        Path dir = Path.of(properties.dir());
        try {
            for (AdminBackupOverviewRepository.BackupRow row : overview.load(OffsetDateTime.now(clock)).recentBackups()) {
                if ("SUCCEEDED".equals(row.status())) {
                    Path candidate = dir.resolve(row.id() + ".dump");
                    if (Files.exists(candidate)) {
                        return candidate;
                    }
                }
            }
        } catch (RuntimeException exception) {
            log.warn("读取备份列表失败：{}", exception.getMessage());
        }
        return null;
    }

    private CommandRunner.Result psql(String database, String sql) {
        return commands.run(List.of(properties.psql(), "-h", target.host(), "-p", target.port(), "-U", target.username(),
                "-d", database, "-tAc", sql), passwordEnv(), properties.commandTimeout());
    }

    private Map<String, String> passwordEnv() {
        return Map.of("PGPASSWORD", target.password());
    }
}
