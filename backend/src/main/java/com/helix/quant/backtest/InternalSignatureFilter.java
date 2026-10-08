package com.helix.quant.backtest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 内部接口签名过滤器：仅拦截 {@code /internal/v1/**} 路径，校验 {@code X-Helix-Internal-Signature}
 * （对原始 body 的 HMAC），不通过即返回 401。校验通过后用 {@link CachedBodyRequest} 缓存 body，
 * 使下游 {@code @RequestBody} 仍能读取（Servlet 输入流默认只能读一次）。
 */
public class InternalSignatureFilter extends OncePerRequestFilter {
    private final InternalRequestSignatureVerifier verifier;

    public InternalSignatureFilter(InternalRequestSignatureVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/internal/v1/")) {
            filterChain.doFilter(request, response);
            return;
        }
        byte[] body = request.getInputStream().readAllBytes();
        String signature = request.getHeader("X-Helix-Internal-Signature");
        if (!verifier.matches(new String(body, StandardCharsets.UTF_8), signature)) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "invalid internal signature");
            return;
        }
        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        private CachedBodyRequest(HttpServletRequest request, byte[] body) { super(request); this.body = body; }
        @Override public ServletInputStream getInputStream() {
            java.io.ByteArrayInputStream input = new java.io.ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { }
            };
        }
        @Override public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
