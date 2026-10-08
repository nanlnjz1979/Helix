package com.helix.quant.simulator;

/**
 * 内部回调的受理结果。
 *
 * @param advanceId 受理的推进 ID
 * @param duplicate 是否为幂等重复受理（该推进此前已成功）；调用方可据此跳过重复处理
 */
public record SimulatorAdvanceAcceptance(String advanceId, boolean duplicate) {
}
