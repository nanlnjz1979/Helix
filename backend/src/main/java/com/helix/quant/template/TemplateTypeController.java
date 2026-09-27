package com.helix.quant.template;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/template-types")
public class TemplateTypeController {
    private final AdminTemplateConfigurationService service;

    public TemplateTypeController(AdminTemplateConfigurationService service) {
        this.service = service;
    }

    @GetMapping
    public List<TemplateType> list() {
        return service.listTypes().stream().filter(type -> "active".equals(type.status())).toList();
    }
}
