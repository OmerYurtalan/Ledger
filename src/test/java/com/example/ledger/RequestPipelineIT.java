package com.example.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cross-cutting behaviour of every API call: request ids, security headers, authentication, rate limit. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.security.api-key=pipeline-key",
        "app.rate-limit.capacity=3",
        "app.rate-limit.refill-per-second=1"
})
class RequestPipelineIT extends IntegrationTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void everyResponseCarriesARequestIdAndSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/customers/999999999").header("X-API-Key", "pipeline-key"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void aSaneClientRequestIdIsKeptButAnUnsafeOneIsReplaced() throws Exception {
        mockMvc.perform(get("/api/v1/customers").header("X-Request-Id", "client-123"))
                .andExpect(header().string("X-Request-Id", "client-123"))
                .andExpect(jsonPath("$.requestId").value("client-123"));

        mockMvc.perform(get("/api/v1/customers").header("X-Request-Id", "bad\nINFO forged log line"))
                .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void meEndpointTellsTheClientWhoTheKeyBelongsTo() throws Exception {
        mockMvc.perform(get("/api/v1/me").header("X-API-Key", "pipeline-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void missingKeyIs401WithAMachineReadableBody() throws Exception {
        mockMvc.perform(get("/api/v1/customers"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "ApiKey"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void callerOverItsRateLimitGets429WithRetryAfter() throws Exception {
        // Capacity is 3: within a handful of back-to-back calls one must be rejected,
        // whatever other tests in this class already spent. Assertions use that very response.
        MockHttpServletResponse rejected = null;
        for (int i = 0; i < 10 && rejected == null; i++) {
            MockHttpServletResponse response = mockMvc.perform(
                    get("/api/v1/customers").header("X-API-Key", "pipeline-key")).andReturn().getResponse();
            if (response.getStatus() == 429) {
                rejected = response;
            }
        }

        assertThat(rejected).as("one of the calls was rate limited").isNotNull();
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("1");
        assertThat(rejected.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
    }
}
