package com.wallet.idempotency;

import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

/** Runs every write operation inside a single database transaction. */
@Component
public class IdempotentExecutor {

    public static final String HEADER = "Idempotency-Key";

    private final TransactionTemplate tx;
    private final JsonMapper json;

    public IdempotentExecutor(TransactionTemplate tx, JsonMapper json) {
        this.tx = tx;
        this.json = json;
    }

    public ResponseEntity<String> execute(String idempotencyKey, String requestFingerprint,
                                          HttpStatus successStatus, Supplier<Object> operation) {
        Object result = tx.execute(status -> operation.get());
        return ResponseEntity.status(successStatus)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.writeValueAsString(result));
    }
}
