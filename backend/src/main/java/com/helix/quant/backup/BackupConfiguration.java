package com.helix.quant.backup;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 备份模块装配。
 *
 * <p>注册 {@link BackupProperties}、命令执行器与数据库连接目标。时钟复用应用里已有的 {@code Clock} Bean
 * （{@code AuthConfiguration#authClock}）——不再新增第二个 {@code Clock} Bean，否则全应用按类型注入 {@code Clock}
 * 的地方会因歧义启动失败。调度器另行用 {@code @ConditionalOnProperty(helix.backup.enabled)} 控制是否运行。</p>
 */
@Configuration
@EnableConfigurationProperties(BackupProperties.class)
public class BackupConfiguration {

    @Bean
    CommandRunner backupCommandRunner() {
        return new ProcessCommandRunner();
    }

    @Bean
    BackupTarget backupTarget(@Value("${spring.datasource.url}") String url,
                              @Value("${spring.datasource.username}") String username,
                              @Value("${spring.datasource.password}") String password) {
        return BackupTarget.parse(url, username, password);
    }
}
