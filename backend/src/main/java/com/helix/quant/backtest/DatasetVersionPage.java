package com.helix.quant.backtest;

import java.util.List;

/** 数据集版本列表（目录规模有限，一次性返回，不做分页）。 */
public record DatasetVersionPage(List<DatasetVersionSummary> items) {
}
