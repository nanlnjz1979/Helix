package com.helix.quant.backup;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 备份存储巡检：检查备份目录所在磁盘的可用空间，低于阈值记 DEGRADED。
 *
 * <p>单机部署下备份与数据库同盘，空间不足会先撑爆备份、再影响数据库，所以单独巡检并告警。</p>
 */
@Service
public class StorageCheckService {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

    private final BackupProperties properties;
    private final BackupRepository repository;
    private final Clock clock;

    public StorageCheckService(BackupProperties properties, BackupRepository repository, Clock clock) {
        this.properties = properties;
        this.repository = repository;
        this.clock = clock;
    }

    /** 巡检一次并写 backup_storage_checks。 */
    public String runCheck() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        String id = "sc_" + STAMP.format(now) + "_" + UUID.randomUUID().toString().substring(0, 8);
        Path dir = Path.of(properties.dir());
        try {
            Files.createDirectories(dir);
            FileStore store = Files.getFileStore(dir);
            long usable = store.getUsableSpace();
            long used = Math.max(0, store.getTotalSpace() - usable);
            if (usable < properties.storageMinFreeBytes()) {
                repository.insertStorageCheck(id, now, "DEGRADED", used, usable, "备份盘可用空间低于阈值");
                return "DEGRADED";
            }
            repository.insertStorageCheck(id, now, "HEALTHY", used, usable, null);
            return "HEALTHY";
        } catch (IOException exception) {
            repository.insertStorageCheck(id, now, "FAILED", 0, 0, exception.getMessage());
            return "FAILED";
        }
    }
}
