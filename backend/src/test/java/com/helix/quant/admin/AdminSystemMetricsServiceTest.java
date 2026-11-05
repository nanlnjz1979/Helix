package com.helix.quant.admin;

import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 系统监控服务取自真实 JVM 与 Micrometer 注册表，不需要 Spring 上下文。 */
class AdminSystemMetricsServiceTest {
    @Test
    void reportsLiveJvmAndOsBasics() {
        AdminSystemMetrics metrics = new AdminSystemMetricsService(new SimpleMeterRegistry()).get();

        assertNotNull(metrics.generatedAt());
        assertNotNull(metrics.jvm().javaVersion());
        assertTrue(metrics.jvm().heapUsedBytes() > 0, "堆已用量应为正数");
        assertTrue(metrics.jvm().heapCommittedBytes() >= metrics.jvm().heapUsedBytes());
        assertTrue(metrics.jvm().uptimeSeconds() >= 0);
        assertFalse(metrics.jvm().garbageCollectors().isEmpty(), "至少应有一个垃圾收集器");
        assertTrue(metrics.os().availableProcessors() >= 1);
        assertFalse(metrics.os().name().isBlank());
        // 空注册表：没有连接池就不展示（而不是给一堆 0 让人以为池是空的），HTTP 计数则如实为 0
        assertNull(metrics.database());
        assertEquals(0L, metrics.http().totalRequests());
    }

    @Test
    void readsConnectionPoolAndHttpMetricsFromRegistry() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        Tags pool = Tags.of("pool", "HikariPool-1");
        // Micrometer gauge 只持有弱引用；测试必须保活被观测对象，否则 GC 后读数会变成 NaN。
        AtomicInteger maxConnections = new AtomicInteger(10);
        AtomicInteger activeConnections = new AtomicInteger(3);
        AtomicInteger idleConnections = new AtomicInteger(7);
        registry.gauge("hikaricp.connections.max", pool, maxConnections);
        registry.gauge("hikaricp.connections.active", pool, activeConnections);
        registry.gauge("hikaricp.connections.idle", pool, idleConnections);
        registry.counter("hikaricp.connections.timeout", pool).increment(2);

        Timer timer = registry.timer("http.server.requests", Tags.of("outcome", "SERVER_ERROR"));
        timer.record(120, TimeUnit.MILLISECONDS);
        timer.record(80, TimeUnit.MILLISECONDS);

        AdminSystemMetrics metrics = new AdminSystemMetricsService(registry).get();

        assertEquals("HikariPool-1", metrics.database().poolName());
        assertEquals(3d, metrics.database().activeConnections().doubleValue(), 0.001d);
        assertEquals(7d, metrics.database().idleConnections().doubleValue(), 0.001d);
        assertEquals(10d, metrics.database().maxConnections().doubleValue(), 0.001d);
        assertEquals(2L, metrics.database().timeouts());

        assertEquals(2L, metrics.http().totalRequests());
        assertEquals(2L, metrics.http().serverErrors());
        assertEquals(0L, metrics.http().clientErrors());
        assertEquals(100d, metrics.http().averageMs(), 0.001d);
        assertEquals(120d, metrics.http().maxMs(), 0.001d);
    }

    @Test
    void mergesTimersPerEndpointAndListsTheSlowest() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        Tags backtests = Tags.of("method", "GET", "uri", "/api/v1/backtests/{runId}", "outcome", "SUCCESS");
        Tags backtestsError = Tags.of("method", "GET", "uri", "/api/v1/backtests/{runId}", "outcome", "SERVER_ERROR");
        Tags me = Tags.of("method", "GET", "uri", "/api/v1/me", "outcome", "SUCCESS");
        registry.timer("http.server.requests", backtests).record(200, TimeUnit.MILLISECONDS);
        registry.timer("http.server.requests", backtestsError).record(1200, TimeUnit.MILLISECONDS);
        registry.timer("http.server.requests", me).record(10, TimeUnit.MILLISECONDS);

        AdminSystemMetrics.Http http = new AdminSystemMetricsService(registry).get().http();

        assertEquals(3L, http.totalRequests());
        assertEquals(1L, http.serverErrors());
        assertEquals(2, http.slowest().size(), "同一 uri 的不同状态码应合并成一行");
        // 最慢的排第一，且同端点的两个状态码已合并（计数相加、最大值取大）
        assertEquals("/api/v1/backtests/{runId}", http.slowest().get(0).uri());
        assertEquals(2L, http.slowest().get(0).count());
        assertEquals(1200d, http.slowest().get(0).maxMs(), 0.001d);
        assertEquals("/api/v1/me", http.slowest().get(1).uri());
    }
}
