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

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthTokenPort tokens,
                                            ApiAuthenticationEntryPoint authenticationEntryPoint,
                                            @Value("${helix.dev.user-header-enabled:false}") boolean devHeaderEnabled,
                                            @Value("${helix.execution.internal-signing-secret:change-me-in-local-only-internal-secret}") String internalSecret) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authz -> {
                    authz.requestMatchers("/api/v1/my/templates", "/api/v1/my/templates/**").authenticated();
                    authz.requestMatchers("/health/**", "/api/v1/auth/**", "/api/v1/templates", "/api/v1/templates/*",
                            "/internal/v1/**", "/error").permitAll();
                    if (devHeaderEnabled) authz.requestMatchers("/api/v1/backtests/**").permitAll();
                    authz.anyRequest().authenticated();
                })
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(authenticationEntryPoint))
                .addFilterBefore(new InternalSignatureFilter(new InternalRequestSignatureVerifier(internalSecret)),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new DevUserHeaderAuthenticationFilter(devHeaderEnabled),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new BearerAuthenticationFilter(tokens), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
