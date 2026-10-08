package com.helix.quant.template;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/**
 * 模板列表分页结果。
 *
 * @param items 当前页模板
 * @param page  分页元信息
 */
public record TemplatePage(List<Template> items, PageInfo page) {
}
