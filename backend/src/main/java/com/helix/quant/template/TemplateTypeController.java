package com.helix.quant.template;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 模板类型的公开查询接口（{@code /api/v1/template-types}），仅返回启用中的类型。
 */
@RestController
@RequestMapping("/api/v1/template-types")
public class TemplateTypeController {
    private final AdminTemplateConfigurationService service;

    public TemplateTypeController(AdminTemplateConfigurationService service) {
        this.service = service;
    }

    /** 列出启用中的模板类型（过滤掉已停用项）。 */
    @GetMapping
    public List<TemplateType> list() {
        return service.listTypes().stream().filter(type -> "active".equals(type.status())).toList();
    }
}
