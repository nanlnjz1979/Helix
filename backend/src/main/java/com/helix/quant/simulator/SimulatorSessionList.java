package com.helix.quant.simulator;

import java.util.List;

/** 模拟会话列表响应体。 */
public record SimulatorSessionList(List<SimulatorSessionResponse> items) {
}
