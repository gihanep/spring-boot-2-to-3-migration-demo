package com.gihanp.demo.invoices;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class InvoiceApiIntegrationTest {

    private static final String VALID_BODY =
            "{\"customerName\":\"Acme Ltd\",\"amount\":125.50,\"currency\":\"USD\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    InvoiceRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    // ---- security ----

    @Test
    void pingIsPublic() throws Exception {
        mvc.perform(get("/api/ping"))
                .andExpect(status().isOk())
                .andExpect(content().string("pong"));
    }

    @Test
    void invoicesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/invoices"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mvc.perform(get("/api/invoices").with(httpBasic("user", "nope")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userCannotDelete() throws Exception {
        Invoice saved = repository.save(new Invoice("Acme Ltd", new java.math.BigDecimal("10.00"), "USD"));
        mvc.perform(delete("/api/invoices/" + saved.getId()).with(httpBasic("user", "password")))
                .andExpect(status().isForbidden());
        assertThat(repository.existsById(saved.getId())).isTrue();
    }

    @Test
    void adminCanDelete() throws Exception {
        Invoice saved = repository.save(new Invoice("Acme Ltd", new java.math.BigDecimal("10.00"), "USD"));
        mvc.perform(delete("/api/invoices/" + saved.getId()).with(httpBasic("admin", "admin-password")))
                .andExpect(status().isNoContent());
        assertThat(repository.existsById(saved.getId())).isFalse();
    }

    // ---- endpoints ----

    @Test
    void createThenFetchInvoice() throws Exception {
        ResultActions created = mvc.perform(post("/api/invoices")
                        .with(httpBasic("user", "password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/invoices/")))
                .andExpect(jsonPath("$.customerName").value("Acme Ltd"))
                .andExpect(jsonPath("$.amount").value(125.50))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        String location = created.andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location).with(httpBasic("user", "password")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"));

        mvc.perform(get("/api/invoices").with(httpBasic("user", "password")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void unknownInvoiceReturns404() throws Exception {
        mvc.perform(get("/api/invoices/9999").with(httpBasic("user", "password")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Invoice not found"))
                .andExpect(jsonPath("$.detail").value("Invoice 9999 not found"));
    }

    // ---- validation ----

    @Test
    void invalidPayloadReturns400WithFieldErrors() throws Exception {
        String bad = "{\"customerName\":\" \",\"amount\":0,\"currency\":\"usd\"}";
        mvc.perform(post("/api/invoices")
                        .with(httpBasic("user", "password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bad))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors", hasItem("amount: amount must be at least 0.01")));
        assertThat(repository.count()).isZero();
    }

    // ---- servlet filter ----

    @Test
    void filterGeneratesRequestIdWhenMissing() throws Exception {
        mvc.perform(get("/api/ping"))
                .andExpect(header().exists(RequestIdFilter.HEADER));
    }

    @Test
    void filterEchoesCallerRequestId() throws Exception {
        mvc.perform(get("/api/ping").header(RequestIdFilter.HEADER, "trace-123"))
                .andExpect(header().string(RequestIdFilter.HEADER, "trace-123"));
    }

    @Test
    void filterAlsoRunsOnRejectedRequests() throws Exception {
        mvc.perform(get("/api/invoices"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(RequestIdFilter.HEADER));
    }
}
