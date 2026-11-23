package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 一只候选股通过的四条规则。
 *
 * @param notCrowded   自身换手分位低于阈值（研究里唯一被证实的正向层）
 * @param moderateGain 最大单日涨幅占比未超阈值（排除跳板式上涨）
 * @param fundamental  ROE 与经营现金流均为正
 * @param relStrong    相对板块强度达标（研究已证伪为负向，默认只作证据展示）
 */
public record SwCandidateRules(
        boolean notCrowded,
        boolean moderateGain,
        boolean fundamental,
        boolean relStrong) {

    static SwCandidateRules from(JsonNode node) {
        return new SwCandidateRules(
                node.path("notCrowded").asBoolean(false),
                node.path("moderateGain").asBoolean(false),
                node.path("fundamental").asBoolean(false),
                node.path("relStrong").asBoolean(false));
    }
}
