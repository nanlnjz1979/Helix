package com.helix.quant.backtest;

import java.util.List;

/** A fully admitted primary dataset and the auxiliary dataset roles frozen for execution. */
public record DatasetAdmissionResult(
        DatasetVersionRecord primary,
        List<AuxiliaryDatasetSummary> auxiliaryComponents) {
    public DatasetAdmissionResult {
        auxiliaryComponents = auxiliaryComponents == null ? List.of() : List.copyOf(auxiliaryComponents);
    }
}
