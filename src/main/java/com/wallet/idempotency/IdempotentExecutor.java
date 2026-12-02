package com.wallet.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.wallet.common.ApiException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Runs a write operation inside one database transaction and, when the client
 * sends an {@code Idempotency-Key}, guarantees the operation takes effect at most once.
 *
 * <p>How it works, all in the same transaction as the money movement:
 * <ol>
 *   <li>{@code INSERT ... ON CONFLICT DO NOTHING} claims the key. If another request
 *       holding the same key is still in flight, Postgres blocks this insert on the
 *       unique index until that request commits, so duplicates are serialized.</li>
 *   <li>If the key was already claimed, the stored response is replayed unchanged.
 *       Reusing a key for a different request is rejected.</li>
 *   <li>Otherwise the operation runs and its response (success or business error)
 *       is stored with the key. If the transaction rolls back, the key is released too,
 *       so a crashed request can be retried safely.</li>
 * </ol>
 */
@Component
public class IdempotentExecutor {

    public static final String HEADER = "Idempotency-Key";
    public static final String HEADER_DOC = "Optional. Any unique string (e.g. a UUID). Retrying with the same key "
            + "returns the original response instead of repeating the operation.";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    private static final int MAX_KEY_LENGTH = 255;

    private record StoredResponse(int status, String body) {
    }

    private record StoredKey(String requestHash, StoredResponse response) {
    }

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    public IdempotentExecutor(TransactionTemplate tx, JdbcClient jdbc, JsonMapper json) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.json = json;
    }

    public ResponseEntity<String> execute(String idempotencyKey, String requestFingerprint,
                                          HttpStatus successStatus, Supplier<Object> operation) {
        if (idempotencyKey == null) {
            Object result = tx.execute(status -> operation.get());
            return toEntity(new StoredResponse(successStatus.value(), json.writeValueAsString(result)), false);
        }

        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY",
                    HEADER + " must be 1-" + MAX_KEY_LENGTH + " characters");
        }
        String requestHash = sha256(requestFingerprint);

        return tx.execute(status -> {
            int claimed = jdbc.sql("INSERT INTO idempotency_keys (idempotency_key, request_hash) "
                            + "VALUES (:key, :hash) ON CONFLICT (idempotency_key) DO NOTHING")
                    .param("key", idempotencyKey)
                    .param("hash", requestHash)
                    .update();

            if (claimed == 0) {
                return replay(idempotencyKey, requestHash);
            }

            StoredResponse response;
            try {
                response = new StoredResponse(successStatus.value(), json.writeValueAsString(operation.get()));
            } catch (ApiException refused) {
                // Business refusals happen before any write, so it is safe to commit and
                // remember them: a retry of a refused transfer gets the same answer.
                response = new StoredResponse(refused.status().value(),
                        json.writeValueAsString(refused.toProblemBody()));
            }

            jdbc.sql("UPDATE idempotency_keys SET response_status = :status, response_body = :body "
                            + "WHERE idempotency_key = :key")
                    .param("status", response.status())
                    .param("body", response.body())
                    .param("key", idempotencyKey)
                    .update();
            return toEntity(response, false);
        });
    }

    private ResponseEntity<String> replay(String key, String requestHash) {
        StoredKey stored = jdbc.sql("SELECT request_hash, response_status, response_body "
                        + "FROM idempotency_keys WHERE idempotency_key = :key")
                .param("key", key)
                .query((rs, n) -> new StoredKey(rs.getString("request_hash"),
                        new StoredResponse(rs.getInt("response_status"), rs.getString("response_body"))))
                .single();

        if (!requestHash.equals(stored.requestHash())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                    "This " + HEADER + " was already used for a different request");
        }
        return toEntity(stored.response(), true);
    }

    private static ResponseEntity<String> toEntity(StoredResponse response, boolean replayed) {
        MediaType type = response.status() >= 400 ? MediaType.APPLICATION_PROBLEM_JSON : MediaType.APPLICATION_JSON;
        return ResponseEntity.status(response.status())
                .contentType(type)
                .header(REPLAYED_HEADER, String.valueOf(replayed))
                .body(response.body());
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
