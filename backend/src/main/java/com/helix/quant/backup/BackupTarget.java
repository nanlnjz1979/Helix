package com.helix.quant.backup;

/**
 * 备份/恢复目标数据库连接信息，由 Spring datasource 配置解析而来。
 *
 * <p>pg_dump / pg_restore / psql 需要 {@code -h host -p port -d database -U username} 与
 * {@code PGPASSWORD} 环境变量；这里把它们从 JDBC URL 中拆出来，避免在配置里重复维护一份连接串。</p>
 */
public record BackupTarget(String host, String port, String database, String username, String password) {

    private static final String PREFIX = "jdbc:postgresql://";

    /** 解析 {@code jdbc:postgresql://host:port/db?params}；仅支持 postgresql，非法格式抛异常。 */
    public static BackupTarget parse(String jdbcUrl, String username, String password) {
        if (jdbcUrl == null || !jdbcUrl.startsWith(PREFIX)) {
            throw new IllegalStateException("helix.backup 仅支持 postgresql 数据源");
        }
        String rest = jdbcUrl.substring(PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash < 0) {
            throw new IllegalStateException("datasource url 缺少数据库名");
        }
        String hostPort = rest.substring(0, slash);
        String database = rest.substring(slash + 1);
        int query = database.indexOf('?');
        if (query >= 0) {
            database = database.substring(0, query);
        }
        String host = hostPort;
        String port = "5432";
        int colon = hostPort.indexOf(':');
        if (colon >= 0) {
            host = hostPort.substring(0, colon);
            port = hostPort.substring(colon + 1);
        }
        if (host.isBlank() || database.isBlank()) {
            throw new IllegalStateException("datasource url 解析失败");
        }
        return new BackupTarget(host, port, database, username == null ? "" : username, password == null ? "" : password);
    }
}
