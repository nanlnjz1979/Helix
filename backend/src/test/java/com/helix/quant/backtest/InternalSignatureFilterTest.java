package com.helix.quant.backtest;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;

import static org.assertj.core.api.Assertions.assertThat;

class InternalSignatureFilterTest {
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
        String body = "{\"event\":\"running\"}";
        Filter filter = new InternalSignatureFilter(new InternalRequestSignatureVerifier("secret"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/backtests/bt_1/events");
        request.setContent(body.getBytes());
        request.addHeader("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign("secret", body));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest().getInputStream().readAllBytes()).isEqualTo(body.getBytes());
    }
}
