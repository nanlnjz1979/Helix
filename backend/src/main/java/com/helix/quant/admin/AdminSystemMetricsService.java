package com.helix.quant.admin;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 系统监控服务：只读 JVM / 操作系统 / 磁盘 / 连接池 / HTTP 指标。
 *
 * <p>JVM、操作系统、磁盘取自 JDK 自带的 MXBean 与 {@link File}，不依赖任何额外基础设施；
 * 连接池与 HTTP 指标取自 Micrometer 的 {@link MeterRegistry}（由 Actuator 自动埋点提供，
 * 但 Actuator 的 HTTP 端点已在 application.yml 里全部关闭，指标只在进程内读取）。</p>
 *
 * <p>取不到的指标返回 {@link #UNKNOWN}（-1）或 null 而不是 0，
 * 让前端能区分「未知」和「空闲」——把未知显示成 0 会让运维误判为健康。</p>
 */
@Service
public class AdminSystemMetricsService {
    /** 读取不到某项指标时的哨兵值。 */
    static final double UNKNOWN = -1d;

    private static final String HTTP_REQUESTS = "http.server.requests";
    private static final String HIKARI_MAX = "hikaricp.connections.max";
    /** 最慢端点列表最多展示几条。 */
    private static final int SLOWEST_LIMIT = 5;

    private final MeterRegistry meterRegistry;

    public AdminSystemMetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /** 生成当前快照。 */
    public AdminSystemMetrics get() {
        return new AdminSystemMetrics(
                OffsetDateTime.now(ZoneOffset.UTC), jvm(), os(), disks(), database(), http());
    }

    private AdminSystemMetrics.Jvm jvm() {
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        MemoryUsage heap = memory.getHeapMemoryUsage();
        MemoryUsage nonHeap = memory.getNonHeapMemoryUsage();

        List<AdminSystemMetrics.GarbageCollector> collectors = new ArrayList<>();
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            collectors.add(new AdminSystemMetrics.GarbageCollector(
                    collector.getName(), collector.getCollectionCount(), collector.getCollectionTime()));
        }

        return new AdminSystemMetrics.Jvm(
                System.getProperty("java.version"),
                runtime.getVmName(),
                runtime.getUptime() / 1000L,
                heap.getUsed(),
                heap.getCommitted(),
                heap.getMax(),
                nonHeap.getUsed(),
                threads.getThreadCount(),
                threads.getPeakThreadCount(),
                collectors);
    }

    private AdminSystemMetrics.Os os() {
        java.lang.management.OperatingSystemMXBean base = ManagementFactory.getOperatingSystemMXBean();
        long totalBytes = 0L;
        long freeBytes = 0L;
        double processCpuLoad = UNKNOWN;
        double systemCpuLoad = UNKNOWN;
        // 物理内存与 CPU 占用只在 com.sun.management 实现上可用，其他 JVM 下保持未知
        if (base instanceof com.sun.management.OperatingSystemMXBean extended) {
            totalBytes = extended.getTotalMemorySize();
            freeBytes = extended.getFreeMemorySize();
            processCpuLoad = extended.getProcessCpuLoad();
            systemCpuLoad = extended.getCpuLoad();
        }
        return new AdminSystemMetrics.Os(
                base.getName(),
                base.getVersion(),
                base.getArch(),
                base.getAvailableProcessors(),
                base.getSystemLoadAverage(),
                totalBytes,
                freeBytes,
                processCpuLoad,
                systemCpuLoad);
    }

    private List<AdminSystemMetrics.Disk> disks() {
        List<AdminSystemMetrics.Disk> result = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) {
            return result;
        }
        for (File root : roots) {
            long total = root.getTotalSpace();
            if (total <= 0L) {
                continue;   // proc、cgroup 这类无容量的挂载点不展示
            }
            result.add(new AdminSystemMetrics.Disk(root.getAbsolutePath(), total, root.getUsableSpace()));
        }
        return result;
    }

    /** 连接池指标；没有注册任何 hikaricp 计量器时返回 null（例如未接数据源）。 */
    private AdminSystemMetrics.Database database() {
        Collection<Gauge> maxGauges = meterRegistry.find(HIKARI_MAX).gauges();
        if (maxGauges.isEmpty()) {
            return null;
        }
        String poolName = maxGauges.iterator().next().getId().getTag("pool");
        return new AdminSystemMetrics.Database(
                poolName,
                gauge("hikaricp.connections.active"),
                gauge("hikaricp.connections.idle"),
                gauge("hikaricp.connections.pending"),
                gauge(HIKARI_MAX),
                gauge("hikaricp.connections.min"),
                Math.round(counter("hikaricp.connections.timeout")));
    }

    /**
     * HTTP 指标；Micrometer 尚未记录任何请求时返回全 0（而不是 null，全 0 是真实状态）。
     *
     * <p>同一个 uri 的不同状态码在 Micrometer 里是多个计时器，这里按「方法 + uri」合并成一行
     * （计数相加、均值按计数加权、最大值取大），否则同一个端点会因为状态码不同重复出现。</p>
     */
    private AdminSystemMetrics.Http http() {
        Collection<Timer> timers = meterRegistry.find(HTTP_REQUESTS).timers();
        long count = 0L;
        long clientErrors = 0L;
        long serverErrors = 0L;
        double totalMs = 0d;
        double maxMs = 0d;
        Map<String, AdminSystemMetrics.Endpoint> byEndpoint = new LinkedHashMap<>();

        for (Timer timer : timers) {
            long timerCount = timer.count();
            double mean = timer.mean(TimeUnit.MILLISECONDS);
            double max = timer.max(TimeUnit.MILLISECONDS);
            count += timerCount;
            totalMs += timer.totalTime(TimeUnit.MILLISECONDS);
            maxMs = Math.max(maxMs, max);

            String outcome = timer.getId().getTag("outcome");
            if ("CLIENT_ERROR".equals(outcome)) {
                clientErrors += timerCount;
            } else if ("SERVER_ERROR".equals(outcome)) {
                serverErrors += timerCount;
            }

            String method = timer.getId().getTag("method");
            String uri = timer.getId().getTag("uri");
            String key = method + " " + uri;
            AdminSystemMetrics.Endpoint merged = byEndpoint.get(key);
            if (merged == null) {
                byEndpoint.put(key, new AdminSystemMetrics.Endpoint(method, uri, timerCount, mean, max));
            } else {
                long mergedCount = merged.count() + timerCount;
                double weighted = mergedCount > 0
                        ? (merged.averageMs() * merged.count() + mean * timerCount) / mergedCount
                        : 0d;
                byEndpoint.put(key, new AdminSystemMetrics.Endpoint(
                        method, uri, mergedCount, weighted, Math.max(merged.maxMs(), max)));
            }
        }

        List<AdminSystemMetrics.Endpoint> slowest = new ArrayList<>(byEndpoint.values());
        slowest.sort(Comparator.comparingDouble(AdminSystemMetrics.Endpoint::maxMs).reversed());
        if (slowest.size() > SLOWEST_LIMIT) {
            slowest = slowest.subList(0, SLOWEST_LIMIT);
        }

        return new AdminSystemMetrics.Http(
                count, clientErrors, serverErrors, count > 0 ? totalMs / count : 0d, maxMs, slowest);
    }

    /** 汇总同名 Gauge 的当前值；该计量器不存在时返回 null。 */
    private Double gauge(String name) {
        Collection<Gauge> gauges = meterRegistry.find(name).gauges();
        if (gauges.isEmpty()) {
            return null;
        }
        double total = 0d;
        for (Gauge item : gauges) {
            total += item.value();
        }
        return total;
    }

    /** 汇总同名 Counter 的累计值；该计量器不存在时返回 0。 */
    private double counter(String name) {
        double total = 0d;
        for (Counter item : meterRegistry.find(name).counters()) {
            total += item.count();
        }
        return total;
    }
}
