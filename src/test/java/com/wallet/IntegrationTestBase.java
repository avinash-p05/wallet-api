package com.wallet;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the full application on a random port against a real Postgres container
 * and talks to it over HTTP, exactly like a client would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTestBase {

    public record Response(int status, JsonNode body, String replayedHeader) {
    }

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private Environment env;

    protected RestClient http;

    @BeforeEach
    void setUpClient() {
        http = RestClient.builder()
                .baseUrl("http://localhost:" + env.getRequiredProperty("local.server.port"))
                .build();
    }

    protected Response post(String path, Object body) {
        return post(path, body, null);
    }

    protected Response post(String path, Object body, String idempotencyKey) {
        RestClient.RequestBodySpec spec = http.post().uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body instanceof String s ? s : json.writeValueAsString(body));
        if (idempotencyKey != null) {
            spec = spec.header("Idempotency-Key", idempotencyKey);
        }
        return spec.exchange((req, res) -> toResponse(res.getStatusCode().value(),
                new String(res.getBody().readAllBytes()), res.getHeaders().getFirst("Idempotent-Replayed")));
    }

    protected Response get(String path) {
        return http.get().uri(path).exchange((req, res) -> toResponse(res.getStatusCode().value(),
                new String(res.getBody().readAllBytes()), null));
    }

    private Response toResponse(int status, String body, String replayed) {
        return new Response(status, body.isBlank() ? null : json.readTree(body), replayed);
    }

    // ---- domain helpers -------------------------------------------------

    protected UUID createAccount(String owner) {
        Response r = post("/accounts", Map.of("ownerName", owner));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.body().get("id").asString());
    }

    protected UUID createAccountWithBalance(String owner, long paise) {
        UUID id = createAccount(owner);
        if (paise > 0) {
            assertThat(deposit(id, paise).status()).isEqualTo(200);
        }
        return id;
    }

    protected Response deposit(UUID accountId, long paise) {
        return post("/accounts/" + accountId + "/deposits", Map.of("amountPaise", paise));
    }

    protected Response transfer(UUID from, UUID to, long paise) {
        return transfer(from, to, paise, null);
    }

    protected Response transfer(UUID from, UUID to, long paise, String idempotencyKey) {
        return post("/transfers", Map.of("fromAccountId", from, "toAccountId", to, "amountPaise", paise),
                idempotencyKey);
    }

    protected long balanceOf(UUID accountId) {
        Response r = get("/accounts/" + accountId);
        assertThat(r.status()).isEqualTo(200);
        return r.body().get("balancePaise").asLong();
    }

    protected long ledgerSumOf(UUID accountId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount_paise), 0) FROM ledger_entries WHERE account_id = :id")
                .param("id", accountId)
                .query(Long.class)
                .single();
    }
}
