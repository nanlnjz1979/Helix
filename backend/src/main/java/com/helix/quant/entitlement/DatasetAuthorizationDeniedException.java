package com.helix.quant.entitlement;

public class DatasetAuthorizationDeniedException extends RuntimeException {
    private final String datasetId;
    private final String datasetVersion;

    public DatasetAuthorizationDeniedException(String datasetId, String datasetVersion) {
        super("当前用户无权访问数据集 " + datasetId + "@" + datasetVersion);
        this.datasetId = datasetId;
        this.datasetVersion = datasetVersion;
    }

    public String datasetId() {
        return datasetId;
    }

    public String datasetVersion() {
        return datasetVersion;
    }
}
