package com.helix.quant.strategy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

@Service
public class StrategyService {
    private final StrategyRepository repository;
    private final ObjectMapper objectMapper;

    public StrategyService(StrategyRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public StrategyPage list(String ownerId, int pageSize) {
        int boundedSize = Math.max(1, Math.min(pageSize, 200));
        return repository.findByOwner(ownerId, boundedSize);
    }

    public StrategyDetail get(String ownerId, String strategyId) {
        if (ownerId == null || ownerId.isBlank() || strategyId == null || strategyId.isBlank()) {
            throw new StrategyValidationException("策略标识不能为空");
        }
        return repository.findDetailByOwner(ownerId, strategyId);
    }

    public StrategyCreated create(String ownerId, CreateStrategyRequest request) {
        validate(ownerId, request);
        return repository.create(ownerId, request, sha256(request.code()));
    }

    public StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId) {
        validate(ownerId, request);
        if (templateVersionId == null || templateVersionId.isBlank()) {
            throw new StrategyValidationException("模板版本标识不能为空");
        }
        return repository.createFromTemplate(ownerId, request, templateVersionId, sha256(request.code()));
    }

    public StrategyVersionPage listVersions(String ownerId, String strategyId) {
        if (ownerId == null || ownerId.isBlank() || strategyId == null || strategyId.isBlank()) {
            throw new StrategyValidationException("策略标识不能为空");
        }
        return repository.findVersionsByOwner(ownerId, strategyId);
    }

    public StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request) {
        validate(ownerId, new CreateStrategyRequest(
                request == null ? null : request.name(),
                request == null ? null : request.description(),
                request == null ? null : request.strategyType(),
                request == null ? null : request.code(),
                request == null ? null : request.parameters()));
        return repository.update(ownerId, strategyId, request, sha256(request.code()));
    }

    private void validate(String ownerId, CreateStrategyRequest request) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new StrategyValidationException("ownerId 不能为空");
        }
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new StrategyValidationException("策略名称不能为空");
        }
        if (request.name().length() > 160) {
            throw new StrategyValidationException("策略名称不能超过 160 个字符");
        }
        if (request.description() != null && request.description().length() > 2000) {
            throw new StrategyValidationException("策略描述不能超过 2000 个字符");
        }
        if (request.strategyType() != null && request.strategyType().length() > 80) {
            throw new StrategyValidationException("策略类型不能超过 80 个字符");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw new StrategyValidationException("策略代码不能为空");
        }
        if (!request.code().contains("initialize(") || !request.code().contains("handle_data(")) {
            throw new StrategyValidationException("策略源码必须提供 initialize 和 handle_data");
        }
        if (request.code().getBytes(StandardCharsets.UTF_8).length > 1_000_000) {
            throw new StrategyValidationException("策略代码不能超过 1 MB");
        }
        if (request.parameters() != null && request.parameters().size() > 200) {
            throw new StrategyValidationException("策略参数不能超过 200 个");
        }
    }

    private String sha256(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }
}
