package com.wallet;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fires many transfers at the same time over real HTTP, against real Postgres,
 * and checks that money is neither created nor destroyed.
 */
class ConcurrentTransferTest extends IntegrationTestBase {

    private static final int THREADS = 32;

    @Test
    void randomConcurrentTransfersConserveTotalMoney() throws Exception {
        int accountCount = 8;
        long startingBalance = 10_000;
        int transferCount = 1_000;

        List<UUID> accounts = new ArrayList<>();
        for (int i = 0; i < accountCount; i++) {
            accounts.add(createAccountWithBalance("user-" + i, startingBalance));
        }

        // Random pairs, so transfers run in both directions between the same accounts:
        // this is the pattern that deadlocks if row locks are taken in the wrong order.
        List<Callable<Response>> calls = new ArrayList<>();
        for (int i = 0; i < transferCount; i++) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            UUID from = accounts.get(rnd.nextInt(accountCount));
            UUID to = accounts.get(rnd.nextInt(accountCount));
            while (to.equals(from)) {
                to = accounts.get(rnd.nextInt(accountCount));
            }
            long amount = 1 + rnd.nextInt(3_000);
            UUID finalTo = to;
            calls.add(() -> transfer(from, finalTo, amount));
        }

        List<Response> responses = runConcurrently(calls);

        long succeeded = responses.stream().filter(r -> r.status() == 201).count();
        long refused = responses.stream().filter(r -> r.status() == 422).count();
        assertThat(succeeded + refused)
                .as("every transfer either succeeds or is refused for insufficient funds; no 5xx")
                .isEqualTo(transferCount);
        assertThat(succeeded).isPositive();

        long total = 0;
        for (UUID account : accounts) {
            long balance = balanceOf(account);
            assertThat(balance).isNotNegative();
            assertThat(balance).as("balance matches ledger").isEqualTo(ledgerSumOf(account));
            total += balance;
        }
        assertThat(total).as("no money created or destroyed").isEqualTo(accountCount * startingBalance);
    }

    @Test
    void concurrentTransfersCannotOverdrawOneAccount() throws Exception {
        // 100 paise available, 50 parallel attempts to send 10: exactly 10 may succeed.
        UUID source = createAccountWithBalance("source", 100);
        UUID sink = createAccount("sink");

        List<Callable<Response>> calls = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            calls.add(() -> transfer(source, sink, 10));
        }

        List<Response> responses = runConcurrently(calls);

        assertThat(responses).filteredOn(r -> r.status() == 201).hasSize(10);
        assertThat(responses).filteredOn(r -> r.status() == 422).hasSize(40);
        assertThat(balanceOf(source)).isZero();
        assertThat(balanceOf(sink)).isEqualTo(100);
    }

    private static List<Response> runConcurrently(List<Callable<Response>> calls) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Response> responses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Response>> futures = calls.stream()
                    .map(call -> pool.submit(() -> {
                        start.await();
                        return call.call();
                    }))
                    .toList();
            start.countDown();
            for (Future<Response> f : futures) {
                responses.add(f.get());
            }
        }
        return responses;
    }
}
