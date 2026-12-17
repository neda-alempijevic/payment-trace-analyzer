package com.paytrace.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MockMvc does not execute the welcome-page forward, so the body of {@code GET /}
 * is read from the page it forwards to. A servlet container does that itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DemoPageTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void homePageContainsSimulatedBanner() throws Exception {
        MvcResult home = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"))
                .andReturn();
        String page = home.getResponse().getForwardedUrl();
        mockMvc.perform(get("/" + page))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("SIMULATED")));
    }
}
