package com.helix.quant.admin;

public interface AdminDatasetRepository {
    AdminDatasetPage findAll();

    AdminDatasetSummary register(DatasetAdminRequest request, String actorId);

    AdminDatasetSummary transition(String datasetId, String version, String targetStatus, String reason, String actorId);
}
