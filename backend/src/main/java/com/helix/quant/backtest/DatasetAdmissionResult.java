package com.helix.quant.backtest;

import java.util.List;

/** A fully admitted primary dataset and the auxiliary dataset roles frozen for execution. */
public record DatasetAdmissionResult(
        DatasetVersionRecord primary,
        List<AuxiliaryDatasetSummary> auxiliaryComponents,
        DatasetBundleSelection selectedBundle) {
    public DatasetAdmissionResult {
        auxiliaryComponents = auxiliaryComponents == null ? List.of() : List.copyOf(auxiliaryComponents);
    }

    /** 非组合数据集的普通准入结果。 */
    public DatasetAdmissionResult(DatasetVersionRecord primary,
                                  List<AuxiliaryDatasetSummary> auxiliaryComponents) {
        this(primary, auxiliaryComponents, null);
    }
}
