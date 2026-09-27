package com.helix.quant.strategy;

public interface StrategyRepository {
    StrategyPage findByOwner(String ownerId, int pageSize);

    StrategyDetail findDetailByOwner(String ownerId, String strategyId);

    StrategyCreated create(String ownerId, CreateStrategyRequest request, String codeHash);

    StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId,
                                       String codeHash);

    StrategyVersionPage findVersionsByOwner(String ownerId, String strategyId);

    StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request, String codeHash);
}
