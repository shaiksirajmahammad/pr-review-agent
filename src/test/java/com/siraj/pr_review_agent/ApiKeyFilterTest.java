package com.siraj.pr_review_agent;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiKeyFilterTest {

    private static int statusFor(ApiKeyFilter filter, String remoteAddr, String key) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/review-agent");
        request.setRemoteAddr(remoteAddr);
        if (key != null) {
            request.addHeader(ApiKeyFilter.HEADER, key);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void withoutConfiguredKeyOnlyLocalRequestsPass() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("");

        assertEquals(200, statusFor(filter, "127.0.0.1", null));
        assertEquals(200, statusFor(filter, "0:0:0:0:0:0:0:1", null));
        assertEquals(401, statusFor(filter, "203.0.113.5", null));
    }

    @Test
    void withConfiguredKeyTheHeaderIsRequired() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");

        assertEquals(200, statusFor(filter, "203.0.113.5", "secret"));
        assertEquals(401, statusFor(filter, "203.0.113.5", "wrong"));
        assertEquals(401, statusFor(filter, "127.0.0.1", null));
    }
}
