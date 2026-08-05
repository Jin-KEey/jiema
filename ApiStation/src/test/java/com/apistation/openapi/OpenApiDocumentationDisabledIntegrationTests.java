package com.apistation.openapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "springdoc.api-docs.enabled=false",
        "springdoc.swagger-ui.enabled=false",
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.traffic.rate-limit-enabled=false",
        "apistation.openapi.traffic.request-log-enabled=false"
})
@AutoConfigureMockMvc
class OpenApiDocumentationDisabledIntegrationTests {

    private final MockMvc mockMvc;

    @Autowired
    OpenApiDocumentationDisabledIntegrationTests(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    void customerSpecificationIsNotExposedWhenSpringdocIsDisabled() throws Exception {
        mockMvc.perform(get("/v3/api-docs/customer-v1"))
                .andExpect(status().isNotFound());
    }
}
