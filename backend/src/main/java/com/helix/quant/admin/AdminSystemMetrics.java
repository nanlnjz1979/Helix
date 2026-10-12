package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 系统监控快照：JVM、操作系统与磁盘。
 *
 * <p>这里只放「进程自身 + 宿主机基础指标」；执行网关、Outbox 积压、依赖服务健康属于运营数据，
 * 由 {@code /api/v1/admin/overview} 提供，前端把两者合并展示，避免两处各算一遍。</p>
 *
 * @param generatedAt 快照生成时间
 * @param jvm Java 进程指标
 * @param os 操作系统指标
 * @param disks 磁盘占用（通常只有根分区）
 */
public record AdminSystemMetrics(
        OffsetDateTime generatedAt,
        Jvm jvm,
        Os os,
        List<Disk> disks,
        Database database,
        Http http) {

    public AdminSystemMetrics {
        disks = disks == null ? List.of() : List.copyOf(disks);
    }

    /**
     * JVM 指标，容量单位为字节。
     *
     * @param heapMaxBytes 堆上限；未设置上限时为 -1，前端按「无上限」展示而不是当成 0
     */
    public record Jvm(
            String javaVersion,
            String jvmName,
            long uptimeSeconds,
            long heapUsedBytes,
            long heapCommittedBytes,
            long heapMaxBytes,
            long nonHeapUsedBytes,
            int threadCount,
            int peakThreadCount,
            List<GarbageCollector> garbageCollectors) {

        public Jvm {
            garbageCollectors = garbageCollectors == null ? List.of() : List.copyOf(garbageCollectors);
        }
    }

    /** 单个垃圾收集器的累计次数与累计耗时。 */
    public record GarbageCollector(String name, long collectionCount, long collectionTimeMs) { }

    /**
     * 操作系统指标。
     *
     * @param loadAverage 1 分钟平均负载；平台不支持时为 -1
     * @param processCpuLoad 本进程 CPU 占用（0~1）；取不到时为 -1
     * @param systemCpuLoad 整机 CPU 占用（0~1）；取不到时为 -1
     */
    public record Os(
            String name,
            String version,
            String arch,
            int availableProcessors,
            double loadAverage,
            long physicalTotalBytes,
            long physicalFreeBytes,
            double processCpuLoad,
            double systemCpuLoad) { }

    /** 磁盘占用；usable 为当前用户可用空间，可能小于空闲空间。 */
    public record Disk(String path, long totalBytes, long usableBytes) { }

    /**
     * 数据库连接池指标（Micrometer 的 hikaricp.*，由 Actuator 自动埋点）。
     *
     * <p>未接入连接池时为 null。各计数为瞬时值，可能为 null（该状态尚未被记录）。</p>
     */
    public record Database(
            String poolName,
            Double activeConnections,
            Double idleConnections,
            Double pendingThreads,
            Double maxConnections,
            Double minConnections,
            long timeouts) { }

    /**
     * HTTP 服务端指标（Micrometer 的 http.server.requests，进程启动以来的累计值）。
     *
     * <p>只做整体聚合 + 最慢端点列表。**不提供跨端点的合并 p95**——把各端点的 p95 取最大值再当成
     * 「全局 p95」是误导性的；要看延迟分布就看 {@code slowest} 里具体是哪个端点慢。</p>
     *
     * @param slowest 最慢的几个端点（按最大耗时倒序）
     */
    public record Http(
            long totalRequests,
            long clientErrors,
            long serverErrors,
            double averageMs,
            double maxMs,
            List<Endpoint> slowest) {

        public Http {
            slowest = slowest == null ? List.of() : List.copyOf(slowest);
        }
    }

    /** 单个 HTTP 端点的累计延迟；uri 用 Micrometer 的模板（如 /api/v1/backtests/{runId}）。 */
    public record Endpoint(String method, String uri, long count, double averageMs, double maxMs) { }
}
