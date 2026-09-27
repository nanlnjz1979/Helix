package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminBackupOverviewServiceWiringTest {
    @Test
    void marksTheProductionConstructorForSpringInjection() throws Exception {
        Constructor<?> constructor = AdminBackupOverviewService.class.getConstructor(AdminBackupOverviewRepository.class);
        assertTrue(constructor.isAnnotationPresent(Autowired.class));
    }
}
