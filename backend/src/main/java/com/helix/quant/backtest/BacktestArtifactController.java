package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/v1/backtests")
public class BacktestArtifactController {
    private final BacktestRunRepository runs;
    private final BacktestArtifactRepository artifacts;
    private final ArtifactStoragePort storage;
    private final boolean devUserHeaderEnabled;

    public BacktestArtifactController(BacktestRunRepository runs, BacktestArtifactRepository artifacts,
                                      ArtifactStoragePort storage,
                                      @Value("${helix.dev.user-header-enabled:false}") boolean devUserHeaderEnabled) {
        this.runs = runs;
        this.artifacts = artifacts;
        this.storage = storage;
        this.devUserHeaderEnabled = devUserHeaderEnabled;
    }

    @GetMapping("/{runId}/artifacts/{name}")
    public ResponseEntity<byte[]> download(@PathVariable String runId, @PathVariable String name,
                                           @RequestHeader(value = "X-Helix-User-Id", required = false) String headerOwner) {
        BacktestArtifactValidator.requireSafeName(name);
        String ownerId = resolveOwner(headerOwner);
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        BacktestArtifact artifact = artifacts.findByRunAndName(run.runId(), name)
                .filter(value -> ownerId.equals(value.ownerId()))
                .orElseThrow(() -> new BacktestNotFoundException(name));
        if (artifact.status() == BacktestArtifactStatus.EXPIRED || artifact.status() == BacktestArtifactStatus.REVOKED
                || (artifact.expiresAt() != null && !artifact.expiresAt().isAfter(OffsetDateTime.now()))) {
            return ResponseEntity.status(410).build();
        }
        if (artifact.status() != BacktestArtifactStatus.AVAILABLE) {
            throw new BacktestNotFoundException(name);
        }
        return storage.read(artifact)
                .map(content -> ResponseEntity.ok().contentType(content.contentType()).body(content.bytes()))
                .orElseThrow(() -> new BacktestNotFoundException(name));
    }

    private String resolveOwner(String headerOwner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.userId();
        }
        if (devUserHeaderEnabled && headerOwner != null && !headerOwner.isBlank()) return headerOwner;
        throw new BacktestValidationException("认证主体缺失");
    }
}
