package com.helix.quant.system;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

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

    @GetMapping("/health/live")
    public HealthResponse live() {
        return up();
    }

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

    private HealthResponse up() {
        return new HealthResponse("UP", OffsetDateTime.now(ZoneOffset.UTC), version);
    }
}
