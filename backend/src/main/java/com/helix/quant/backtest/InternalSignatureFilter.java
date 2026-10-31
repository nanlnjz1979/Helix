package com.helix.quant.backtest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

/**
 * 内部接口签名过滤器：仅拦截 {@code /internal/v1/**} 路径，校验 {@code X-Helix-Internal-Signature}
 * （对原始 body 的 HMAC），不通过即返回 401。校验通过后用 {@link CachedBodyRequest} 缓存 body，
 * 使下游 {@code @RequestBody} 仍能读取（Servlet 输入流默认只能读一次）。
 *
 * <p>签名有两代，见 {@link InternalRequestSignatureVerifier}：带 {@code X-Helix-Internal-Timestamp}
 * 的请求按 v2（method + timestamp + body）校验，且时间戳必须落在
 * {@link InternalRequestSignatureVerifier#MAX_SKEW_SECONDS} 之内；不带时间戳的按 v1 只校验 body。
 * v1 是可重放的，{@code requireTimestamped} 打开后直接拒绝，用于网关升级完成后的收口。</p>
 */
public class InternalSignatureFilter extends OncePerRequestFilter {
    /** Worker 请求允许冻结的输出预算；内部回调不得超过同一上限。 */
    static final long MAX_SUPPORTED_BODY_BYTES = 16_777_216L;
    static final long DEFAULT_MAX_BODY_BYTES = MAX_SUPPORTED_BODY_BYTES;
    private static final int READ_BUFFER_BYTES = 8_192;

    private final InternalRequestSignatureVerifier verifier;
    private final boolean requireTimestamped;
    private final Clock clock;
    private final long maxBodyBytes;

    /** 兼容构造器：不要求时间戳，使用系统时钟。 */
    public InternalSignatureFilter(InternalRequestSignatureVerifier verifier) {
        this(verifier, false, Clock.systemUTC(), DEFAULT_MAX_BODY_BYTES);
    }

    public InternalSignatureFilter(InternalRequestSignatureVerifier verifier, boolean requireTimestamped, Clock clock) {
        this(verifier, requireTimestamped, clock, DEFAULT_MAX_BODY_BYTES);
    }

    public InternalSignatureFilter(InternalRequestSignatureVerifier verifier, boolean requireTimestamped, Clock clock,
                                   long maxBodyBytes) {
        if (maxBodyBytes <= 0 || maxBodyBytes > MAX_SUPPORTED_BODY_BYTES) {
            throw new IllegalArgumentException("maxBodyBytes must be between 1 and " + MAX_SUPPORTED_BODY_BYTES);
        }
        this.verifier = verifier;
        this.requireTimestamped = requireTimestamped;
        this.clock = clock;
        this.maxBodyBytes = maxBodyBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/internal/v1/")) {
            filterChain.doFilter(request, response);
            return;
        }
        if (request.getContentLengthLong() > maxBodyBytes) {
            rejectOversizedBody(response);
            return;
        }
        byte[] body = readBodyWithinLimit(request);
        if (body == null) {
            rejectOversizedBody(response);
            return;
        }
        String signature = request.getHeader("X-Helix-Internal-Signature");
        if (!signed(request, body, signature)) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "invalid internal signature");
            return;
        }
        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    /** 返回 {@code null} 表示请求体超过上限；读取过程中不会保留超限部分。 */
    private byte[] readBodyWithinLimit(HttpServletRequest request) throws IOException {
        long declaredLength = request.getContentLengthLong();
        int initialCapacity = declaredLength >= 0 ? (int) declaredLength : READ_BUFFER_BYTES;
        ByteArrayOutputStream body = new ByteArrayOutputStream(initialCapacity);
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        ServletInputStream input = request.getInputStream();
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBodyBytes) return null;
            body.write(buffer, 0, read);
        }
        return body.toByteArray();
    }

    private static void rejectOversizedBody(HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "internal request body too large");
    }

    /** 按请求头决定走 v2 还是 v1 校验；带时间戳却校验不过时不做 v1 回退。 */
    private boolean signed(HttpServletRequest request, byte[] body, String signature) {
        String timestampHeader = request.getHeader(InternalRequestSignatureVerifier.TIMESTAMP_HEADER);
        String text = new String(body, StandardCharsets.UTF_8);
        if (timestampHeader == null || timestampHeader.isBlank()) {
            // 没有时间戳只能按 v1 校验 body；这条路径可以被重放，收口后关闭。
            return !requireTimestamped && verifier.matches(text, signature);
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException exception) {
            return false;
        }
        long now = clock.instant().getEpochSecond();
        if (Math.abs(now - timestamp) > InternalRequestSignatureVerifier.MAX_SKEW_SECONDS) {
            return false;
        }
        // 时间戳在签名原文里，改时间戳就验不过；这里不因为验签失败而回退到 v1，
        // 否则攻击者只要附一个过期时间戳就能把请求降级成可重放的 v1。
        return verifier.matchesV2(request.getMethod(), timestamp, text, signature);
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
