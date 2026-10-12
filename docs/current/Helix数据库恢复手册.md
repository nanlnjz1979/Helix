# Helix 数据库恢复手册

> 适用：Helix 后端单机部署（PostgreSQL 与 Helix 同机）。
> 演练脚本（`RecoveryDrillService`）与人工恢复**使用同一套 pg_restore 命令**，只是目标库不同——演练恢复到临时库 `helix_restore_verify`，人工恢复到生产库 `helix`。

## 1. 备份长什么样

- 备份有两个来源：管理后台「备份恢复」页点**立即备份**（手动，需 `ADMIN_BACKUP_OPERATE` 权限），或后端定时任务（`helix.backup.enabled=true` 时启用，默认关闭）。两者都调用同一套 `BackupService`。
- 文件在 `HELIX_BACKUP_DIR`（默认 `/var/backups/helix`），命名 `bk_<UTC时间戳>_<随机>.dump`，格式为 `pg_dump -Fc`（自定义格式，自带压缩）。
- 每条备份在库表 `backup_snapshots` 有对应记录（`status`、`checksum_status`、`size_bytes`、`completed_at`）。管理后台「备份恢复」页可查看。
- 校验状态 `VERIFIED` 表示该 dump 能被 `pg_restore --list` 解析（结构完整）。

## 2. 恢复前检查

1. 确认要恢复的快照：后台页面「备份历史」里挑一个 `SUCCEEDED` + `VERIFIED` 的 `id`（点该行**恢复指引**会直接把下面几步的命令连同 dump 路径一起列出来），或直接 `ls -lt $HELIX_BACKUP_DIR`。
2. 记下当前数据库版本与快照时间：若快照**早于**当前 schema（例如之后跑过新迁移），恢复后需要再补跑迁移（见步骤 6）。
3. 确认磁盘空间足够（`df -h $HELIX_BACKUP_DIR`）。

## 3. 停止写入

```bash
# 停 Helix 应用，避免恢复过程中仍有写入
# 视部署方式：systemctl stop helix-api / docker compose stop helix-api / kill <pid>
```

> 恢复期间**必须停应用**。不停会导致恢复出的数据与内存态/进行中的事务不一致。

## 4. 备份当前库（可回滚）

恢复是破坏性的，先给现状留一份：

```bash
TS=$(date -u +%Y%m%d%H%M%S)
pg_dump -h 127.0.0.1 -p 5432 -U helix -Fc -f "/var/backups/helix/pre_restore_$TS.dump" helix
```

（`PGPASSWORD` 环境变量或 `~/.pgpass` 提供密码。）

## 5. 恢复

```bash
DUMP=/var/backups/helix/bk_20261010_120000_abcd1234.dump   # 换成要恢复的快照

# 5.1 删旧库、建空库
psql -h 127.0.0.1 -p 5432 -U helix -d postgres -c 'DROP DATABASE IF EXISTS helix;'
psql -h 127.0.0.1 -p 5432 -U helix -d postgres -c 'CREATE DATABASE helix;'

# 5.2 恢复（自定义格式用 pg_restore；-j 并行加速）
pg_restore -h 127.0.0.1 -p 5432 -U helix -d helix -j 4 "$DUMP"
```

> 若 `pg_restore` 报某些对象已存在，说明目标库非空——确认是否漏了 5.1。
> `pg_restore` 退出码非 0 不一定是致命错误（如缺 owner/权限的告警），务必看输出里是否有 `error:`。

## 6. 补跑迁移（仅当快照早于当前 schema）

```bash
cd /path/to/helix/backend
# 应用启动时会自动跑 flyway（spring.flyway.enabled=true），也可手动：
# mvn -o flyway:migrate -Dflyway.url=jdbc:postgresql://127.0.0.1:5432/helix -Dflyway.user=helix -Dflyway.password=...
```

## 7. 启动与校验

```bash
# 起应用（会校验 flyway validate-on-migrate）
# 校验：
psql -h 127.0.0.1 -p 5432 -U helix -d helix -tAc "SELECT count(*) FROM strategies;"
psql -h 127.0.0.1 -p 5432 -U helix -d helix -tAc "SELECT count(*) FROM backtest_runs;"
# 打开管理后台「运营总览」「备份恢复」，确认数据与告警正常
```

## 8. 回滚（恢复失败时）

```bash
psql -h 127.0.0.1 -p 5432 -U helix -d postgres -c 'DROP DATABASE IF EXISTS helix;'
psql -h 127.0.0.1 -p 5432 -U helix -d postgres -c 'CREATE DATABASE helix;'
pg_restore -h 127.0.0.1 -p 5432 -U helix -d helix -j 4 "/var/backups/helix/pre_restore_<TS>.dump"
```

## 9. 定期演练

- 后端会按 `helix.backup.drill-interval-ms`（默认 7 天）自动把最近一次成功备份恢复到临时库 `helix_restore_verify` 并抽查，实测 RTO 写入 `backup_recovery_drills`。
- 演练**绝不触碰生产库**；临时库用完即删。
- 若演练失败或长期未做，后台「备份恢复」页会出 `DRILL_FAILED` / `DRILL_STALE` 告警。

## 10. 常见问题

| 现象 | 处理 |
|---|---|
| `pg_dump: server version ... pg_dump version ...` | 客户端 pg_dump 版本必须 ≥ 服务器版本，升级客户端 |
| `could not create lock file /var/run/postgresql/...` | 无该目录权限；用 `-k <可写目录>` 指定 socket 目录 |
| `pg_restore: error: ... already exists` | 目标库非空，先按 5.1 重建空库 |
| 恢复后表缺列/报错 | 快照早于当前 schema，按第 6 步补跑迁移 |
| 备份页全空 | 备份任务未启用（`HELIX_BACKUP_ENABLED=true`）或尚无记录 |
