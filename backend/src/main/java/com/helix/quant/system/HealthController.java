package com.helix.quant.system;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * 健康检查端点。
 *
 * <ul>
 *   <li>{@code /health/live}：存活探针，只要进程在运行即返回 UP，不检查依赖。</li>
 *   <li>{@code /health/ready}：就绪探针，探测数据库连通性；失败返回 503。</li>
 * </ul>
 */
@RestController
public class HealthController {

    private final JdbcOperations jdbcTemplate;
    private final String version;

    public HealthController(
            JdbcOperations jdbcTemplate,
            @Value("${helix.application.version:0.1.0}") String version) {
        this.jdbcTemplate = jdbcTemplate;
        this.version = version;
    }

    // 存活探针：不触碰外部依赖。
    @GetMapping("/health/live")
    public HealthResponse live() {
        return up();
    }

    // 就绪探针：执行 SELECT 1 探测数据库，异常时返回 503（不向上抛出）。
    @GetMapping("/health/ready")
    public ResponseEntity<?> ready() {
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(up());
        } catch (RuntimeException exception) {
            return ResponseEntity.status(503)
                    .body(new ErrorResponse(
                            "DEPENDENCY_UNAVAILABLE",
                            "服务依赖暂不可用",
                            UUID.randomUUID().toString()));
        }
    }

    // 构造 UP 响应，checkedAt 固定用 UTC。
    private HealthResponse up() {
        return new HealthResponse("UP", OffsetDateTime.now(ZoneOffset.UTC), version);
    }
}
