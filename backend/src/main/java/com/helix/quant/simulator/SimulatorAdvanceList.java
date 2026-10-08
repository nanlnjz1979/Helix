package com.helix.quant.simulator;

import java.util.List;

/**
 * 推进记录分页响应。
 *
 * @param page 当前页码（从 1 起）
 * @param pageSize 每页条数
 * @param hasNext 是否还有下一页（实现上多取一条探测）
 */
public record SimulatorAdvanceList(
        List<SimulatorAdvanceResponse> items,
        int page,
        int pageSize,
        boolean hasNext) {
}
