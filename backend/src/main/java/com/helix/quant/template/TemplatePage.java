package com.helix.quant.template;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record TemplatePage(List<Template> items, PageInfo page) {
}
