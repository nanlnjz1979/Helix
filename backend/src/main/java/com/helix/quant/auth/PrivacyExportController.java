package com.helix.quant.auth;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 隐私导出入口：发起导出（202）与下载（一次性）。
 * 下载以当前登录用户为归属条件，并以附件形式返回 JSON 快照。
 */
@RestController
@RequestMapping("/api/v1/privacy/export")
public class PrivacyExportController {
    private final PrivacyExportService service;

    public PrivacyExportController(PrivacyExportService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<PrivacyExportResponse> request(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        return ResponseEntity.accepted().body(service.request(principal.userId(), principal.sessionId()));
    }

    @GetMapping("/{exportId}")
    public ResponseEntity<String> download(Authentication authentication, @PathVariable String exportId) {
        AuthPrincipal principal = principal(authentication);
        PrivacyExportDownload download = service.download(principal.userId(), exportId);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"helix-privacy-export-" + download.exportId() + ".json\"")
                .body(download.payloadJson());
    }

    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
