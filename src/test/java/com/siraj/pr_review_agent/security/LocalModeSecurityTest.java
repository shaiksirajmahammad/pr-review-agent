package com.siraj.pr_review_agent.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.filter.ForwardedHeaderFilter;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Without "Sign in with GitHub": this machine is admin, every other machine is refused. */
@SpringBootTest
class LocalModeSecurityTest {

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new ForwardedHeaderFilter())   // as in the running app (forward-headers-strategy)
                .apply(springSecurity()).build();
    }

    @Test
    void requestsFromThisMachineAreAdmin() throws Exception {
        mvc.perform(get("/api/me"))   // MockMvc requests come from 127.0.0.1
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.mode").value("local"))
                .andExpect(jsonPath("$.login").value("local"))
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"));
        mvc.perform(get("/reviews/history")).andExpect(status().isOk());
    }

    @Test
    void forwardingHeadersCannotFakeThisMachine() throws Exception {
        for (String header : new String[] {"X-Forwarded-For", "Forwarded"}) {
            String value = header.equals("Forwarded") ? "for=127.0.0.1" : "127.0.0.1";
            // Another machine pretending to be this one
            mvc.perform(get("/reviews/history").header(header, value)
                            .with(r -> { r.setRemoteAddr("203.0.113.7"); return r; }))
                    .andExpect(status().isUnauthorized());
            // A proxy on this machine passing on someone else's request
            mvc.perform(get("/reviews/history").header(header, value))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void requestsFromOtherMachinesAreRefused() throws Exception {
        mvc.perform(get("/reviews/history").with(r -> { r.setRemoteAddr("203.0.113.7"); return r; }))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/").with(r -> { r.setRemoteAddr("203.0.113.7"); return r; }))
                .andExpect(status().isOk());   // the page itself is public; it shows the sign-in state
    }
}
