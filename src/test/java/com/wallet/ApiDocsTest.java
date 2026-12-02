package com.wallet;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiDocsTest extends IntegrationTestBase {

    @Test
    void openApiSpecDescribesAllEndpoints() {
        Response r = get("/v3/api-docs");

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("paths").propertyNames())
                .contains("/accounts", "/accounts/{id}", "/accounts/{id}/deposits", "/transfers");
    }

    @Test
    void swaggerUiIsServedAndRootRedirectsToIt() {
        int ui = http.get().uri("/swagger-ui/index.html").exchange((req, res) -> res.getStatusCode().value());
        int root = http.get().uri("/").exchange((req, res) -> res.getStatusCode().value());

        assertThat(ui).isEqualTo(200);
        assertThat(root).isEqualTo(302);
    }
}
