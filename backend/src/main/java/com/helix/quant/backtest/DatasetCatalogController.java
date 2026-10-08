package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据集目录查询入口。
 *
 * <p>路径前缀 {@code /api/v1/datasets}：{@code GET} 列出当前用户可见的就绪数据集版本；
 * {@code GET /{datasetId}/versions/{version}/quality} 查询单版本质量摘要。
 * 需已登录（{@link AuthPrincipal}）；列表按用户可见性过滤，质量查询对无权限用户抛授权拒绝异常。
 */
@RestController
@RequestMapping("/api/v1/datasets")
public class DatasetCatalogController {
    private final DatasetCatalogService service;

    public DatasetCatalogController(DatasetCatalogService service) {
        this.service = service;
    }

    @GetMapping
    public DatasetVersionPage list(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        return service.listReady(principal.userId());
    }

    @GetMapping("/{datasetId}/versions/{version}/quality")
    public DatasetQualitySummary quality(Authentication authentication, @PathVariable String datasetId,
                                         @PathVariable String version) {
        AuthPrincipal principal = requirePrincipal(authentication);
        return service.getQuality(principal.userId(), datasetId, version);
    }

    private AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
