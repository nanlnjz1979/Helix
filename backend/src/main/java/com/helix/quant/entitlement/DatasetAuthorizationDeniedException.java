package com.helix.quant.entitlement;

/** 当前用户无权访问指定数据集版本时抛出，携带数据集与版本以便调用方定位。 */
public class DatasetAuthorizationDeniedException extends RuntimeException {
    // 被拒访问的数据集标识与版本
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
