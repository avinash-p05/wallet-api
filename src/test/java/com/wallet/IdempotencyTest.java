package com.wallet;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyTest extends IntegrationTestBase {

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private long transferCount(UUID from) {
        return jdbc.sql("SELECT COUNT(*) FROM transfers WHERE from_account_id = :id")
                .param("id", from).query(Long.class).single();
    }

    @Test
    void retriedTransferWithSameKeyMovesMoneyOnce() {
        UUID asha = createAccountWithBalance("Asha", 10_000);
        UUID ravi = createAccount("Ravi");
        String key = newKey();

        Response first = transfer(asha, ravi, 3_000, key);
        Response retry = transfer(asha, ravi, 3_000, key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(first.replayedHeader()).isEqualTo("false");
        assertThat(retry.status()).isEqualTo(201);
        assertThat(retry.replayedHeader()).isEqualTo("true");
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(balanceOf(asha)).isEqualTo(7_000);
        assertThat(balanceOf(ravi)).isEqualTo(3_000);
        assertThat(transferCount(asha)).isEqualTo(1);
    }

    @Test
    void retriedDepositWithSameKeyCreditsOnce() {
        UUID asha = createAccount("Asha");
        String key = newKey();
        String body = "{\"amountPaise\": 500}";

        post("/accounts/" + asha + "/deposits", body, key);
        post("/accounts/" + asha + "/deposits", body, key);

        assertThat(balanceOf(asha)).isEqualTo(500);
    }

    @Test
    void reusingKeyForDifferentRequestIsRejected() {
        UUID asha = createAccountWithBalance("Asha", 10_000);
        UUID ravi = createAccount("Ravi");
        String key = newKey();

        transfer(asha, ravi, 1_000, key);
        Response reused = transfer(asha, ravi, 2_000, key);

        assertThat(reused.status()).isEqualTo(422);
        assertThat(reused.body().get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(balanceOf(asha)).isEqualTo(9_000);
    }

    @Test
    void refusedTransferIsReplayedAsRefusedEvenAfterFundsArrive() {
        UUID asha = createAccountWithBalance("Asha", 100);
        UUID ravi = createAccount("Ravi");
        String key = newKey();

        Response refused = transfer(asha, ravi, 500, key);
        deposit(asha, 1_000);
        Response retry = transfer(asha, ravi, 500, key);

        assertThat(refused.status()).isEqualTo(422);
        assertThat(retry.status()).isEqualTo(422);
        assertThat(retry.replayedHeader()).isEqualTo("true");
        assertThat(balanceOf(asha)).isEqualTo(1_100);
        assertThat(balanceOf(ravi)).isZero();
    }

    @Test
    void concurrentDuplicatesWithSameKeyMoveMoneyOnce() throws Exception {
        UUID asha = createAccountWithBalance("Asha", 10_000);
        UUID ravi = createAccount("Ravi");
        String key = newKey();
        int attempts = 20;

        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Response>> calls = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            calls.add(() -> {
                start.await();
                return transfer(asha, ravi, 1_000, key);
            });
        }

        List<Response> responses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(attempts)) {
            List<Future<Response>> futures = calls.stream().map(pool::submit).toList();
            start.countDown();
            for (Future<Response> f : futures) {
                responses.add(f.get());
            }
        }

        assertThat(responses).allSatisfy(r -> assertThat(r.status()).isEqualTo(201));
        assertThat(responses).filteredOn(r -> "false".equals(r.replayedHeader())).hasSize(1);
        assertThat(balanceOf(asha)).isEqualTo(9_000);
        assertThat(balanceOf(ravi)).isEqualTo(1_000);
        assertThat(transferCount(asha)).isEqualTo(1);
    }

    @Test
    void blankOrOversizedKeyIsRejected() {
        UUID asha = createAccountWithBalance("Asha", 1_000);
        UUID ravi = createAccount("Ravi");

        assertThat(transfer(asha, ravi, 100, " ").status()).isEqualTo(400);
        assertThat(transfer(asha, ravi, 100, "k".repeat(256)).status()).isEqualTo(400);
        assertThat(balanceOf(asha)).isEqualTo(1_000);
    }
}
