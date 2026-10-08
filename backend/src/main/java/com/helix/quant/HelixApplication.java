package com.helix.quant;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Helix 后端应用入口。
 *
 * <p>{@link SpringBootApplication} 启用自动配置与组件扫描（扫描 {@code com.helix.quant} 及其子包）；
 * {@link EnableScheduling} 开启定时任务（用于数据集巡检、告警等周期性作业）。</p>
 */
@SpringBootApplication
@EnableScheduling
public class HelixApplication {

    public static void main(String[] args) {
        SpringApplication.run(HelixApplication.class, args);
    }
}
