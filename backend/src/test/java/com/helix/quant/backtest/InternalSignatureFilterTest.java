package com.helix.quant.backtest;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalSignatureFilterTest {
    private static final String BODY = "{\"event\":\"running\"}";
    private static final int DEFAULT_MAX_BODY_BYTES = 16_777_216;
    private static final long NOW = Instant.parse("2026-10-21T12:00:00Z").getEpochSecond();
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);

    @Test
    void rejectsUnsignedInternalRequestBeforeController() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent("{}".getBytes());
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void allowsSignedInternalRequestAndPreservesBody() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(BODY.getBytes());
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", BODY));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest().getInputStream().readAllBytes()).isEqualTo(BODY.getBytes());
    }

    @Test
    void acceptsTimestampedSignatureWithinSkew() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), true, CLOCK);
        MockHttpServletRequest request = signedV2(NOW - 30);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void rejectsTimestampedSignatureOutsideSkew() throws Exception {
        // 抓到的请求过一会儿再重放：时间戳不在窗口内，直接拒。
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), false, CLOCK);
        MockHttpServletRequest request = signedV2(NOW - InternalRequestSignatureVerifier.MAX_SKEW_SECONDS - 1);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void rejectsFutureTimestampsBeyondSkew() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), false, CLOCK);
        MockHttpServletRequest request = signedV2(NOW + InternalRequestSignatureVerifier.MAX_SKEW_SECONDS + 60);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void tamperedTimestampBreaksTheSignature() throws Exception {
        // 时间戳在签名原文里，攻击者改时间戳想让重放生效，签名就对不上了。
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), false, CLOCK);
        MockHttpServletRequest request = signedV2(NOW - 3600);
        request.removeHeader(InternalRequestSignatureVerifier.TIMESTAMP_HEADER);
        request.addHeader(InternalRequestSignatureVerifier.TIMESTAMP_HEADER, String.valueOf(NOW));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void staleTimestampDoesNotFallBackToBodyOnlySignature() throws Exception {
        // 带时间戳却验不过时不能回退到 v1：否则附一个过期时间戳就能降级成可重放的签名。
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), false, CLOCK);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(BODY.getBytes());
        request.addHeader(InternalRequestSignatureVerifier.TIMESTAMP_HEADER, String.valueOf(NOW - 3600));
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", BODY));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void rejectsBodyOnlySignatureOnceTimestampsAreRequired() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"), true, CLOCK);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(BODY.getBytes());
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", BODY));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void rejectsConfiguredLimitAboveWorkerOutputBudget() {
        assertThatThrownBy(() -> new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"),
                false, CLOCK, 16_777_217L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("16777216");
    }

    @Test
    void acceptsWorkerResultAboveFormerOneMiBDefaultLimit() throws Exception {
        // 回测结果包含完整交易明细和曲线，1.4 MiB 级别是正常大小；默认上限必须覆盖
        // worker 冻结请求中的 16 MiB 输出预算，而不是把正常结果误判为攻击请求。
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        String body = "x".repeat(1_500_000);
        MockHttpServletRequest request = new MockHttpServletRequest("POST",
                "/internal/v1/backtests/bt_1/result");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", body));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void rejectsInternalRequestBodyAboveTheDefaultLimit() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        MockHttpServletRequest request = oversizedSignedRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        // 即使签名正确，也必须在把完整请求体读入堆之前拒绝。
        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void enforcesTheLimitWhenContentLengthIsUnknown() throws Exception {
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        MockHttpServletRequest request = oversizedSignedRequestWithoutContentLength();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        // chunked 请求不能靠 Content-Length 判断，读取过程本身必须有硬上限。
        assertThat(response.getStatus()).isEqualTo(413);
    }

    private static MockHttpServletRequest oversizedSignedRequest() {
        String body = "x".repeat(DEFAULT_MAX_BODY_BYTES + 1);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", body));
        return request;
    }

    private static MockHttpServletRequest oversizedSignedRequestWithoutContentLength() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events") {
            @Override public int getContentLength() { return -1; }
            @Override public long getContentLengthLong() { return -1; }
        };
        String body = "x".repeat(DEFAULT_MAX_BODY_BYTES + 1);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", body));
        return request;
    }

    private static MockHttpServletRequest signedV2(long timestamp) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(BODY.getBytes());
        request.addHeader(InternalRequestSignatureVerifier.TIMESTAMP_HEADER, String.valueOf(timestamp));
        request.addHeader("X-Helix-Internal-Signature",
                InternalRequestSignatureVerifier.signV2("secret", "POST", timestamp, BODY));
        return request;
    }
}
