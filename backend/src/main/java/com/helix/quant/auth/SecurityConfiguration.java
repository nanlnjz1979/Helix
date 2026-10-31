package com.helix.quant.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import com.helix.quant.backtest.InternalRequestSignatureVerifier;
import com.helix.quant.backtest.InternalSignatureFilter;
import org.springframework.beans.factory.annotation.Value;

/**
 * Spring Security 过滤器链装配（无状态、关闭 CSRF）。
 * 除白名单路径外一律要求认证；过滤器顺序为：内部签名校验 → 开发态用户头 → Bearer 令牌。
 * 注意：devHeaderEnabled 为 true 时会放行 /api/v1/backtests/** 并启用可伪造身份的开发头过滤器，仅限本地开发。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthTokenPort tokens,
                                            SessionRepository sessions,
                                            ApiAuthenticationEntryPoint authenticationEntryPoint,
                                            java.time.Clock clock,
                                            @Value("${helix.dev.user-header-enabled:false}") boolean devHeaderEnabled,
                                            @Value("${helix.execution.internal-signing-secret:}") String internalSecret,
                                            @Value("${helix.execution.require-timestamped-signature:false}") boolean requireTimestampedSignature,
                                            @Value("${helix.execution.internal-max-body-bytes:16777216}") long internalMaxBodyBytes) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(sessionPolicy -> sessionPolicy.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authz -> {
                    authz.requestMatchers("/api/v1/my/templates", "/api/v1/my/templates/**").authenticated();
                    authz.requestMatchers("/health/**", "/api/v1/auth/**", "/api/v1/templates", "/api/v1/templates/*",
                            "/internal/v1/**", "/error").permitAll();
                    if (devHeaderEnabled) authz.requestMatchers("/api/v1/backtests/**").permitAll();
                    authz.anyRequest().authenticated();
                })
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(authenticationEntryPoint))
                .addFilterBefore(new InternalSignatureFilter(new InternalRequestSignatureVerifier(internalSecret),
                                requireTimestampedSignature, clock, internalMaxBodyBytes),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new DevUserHeaderAuthenticationFilter(devHeaderEnabled),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new BearerAuthenticationFilter(tokens, sessions), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
