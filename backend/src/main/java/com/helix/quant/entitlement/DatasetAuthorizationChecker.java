package com.helix.quant.entitlement;

public interface DatasetAuthorizationChecker {
    void requireAccess(String userId, String datasetId, String datasetVersion);

    boolean hasAccess(String userId, String datasetId, String datasetVersion);
}
