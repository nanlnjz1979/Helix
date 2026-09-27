package com.helix.quant.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationServiceException;

import static org.assertj.core.api.Assertions.assertThat;

class ApiAuthenticationEntryPointTest {
    @Test
    void writesStructured401Response() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new ApiAuthenticationEntryPoint(new ObjectMapper()).commence(
                new MockHttpServletRequest(), response,
                new AuthenticationServiceException("missing"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("AUTHENTICATION_REQUIRED");
    }
}
