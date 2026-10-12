package com.helix.quant.template;

/**
 * 模板目录的汇总计数。
 *
 * <p>由服务端在应用同一组过滤条件后统计，与分页无关；前端不应再用当前页 items 自行累加，
 * 否则在结果被 LIMIT 截断时会显示成"目录总量"。</p>
 *
 * @param total     满足过滤条件的模板数
 * @param published 其中状态为 published 的数量
 * @param offline   其中状态为 offline 的数量
 */
public record TemplateCatalogSummary(long total, long published, long offline) {
}
