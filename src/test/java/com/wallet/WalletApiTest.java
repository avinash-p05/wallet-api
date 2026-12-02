package com.wallet;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class WalletApiTest extends IntegrationTestBase {

    @Test
    void createsAccountWithZeroBalance() {
        Response r = post("/accounts", Map.of("ownerName", "Asha"));

        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("ownerName").asString()).isEqualTo("Asha");
        assertThat(r.body().get("balancePaise").asLong()).isZero();
    }

    @Test
    void depositIncreasesBalanceAndIsRecordedInLedger() {
        UUID account = createAccount("Asha");

        Response r = deposit(account, 50_000);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("balancePaise").asLong()).isEqualTo(50_000);
        assertThat(balanceOf(account)).isEqualTo(50_000);
        assertThat(ledgerSumOf(account)).isEqualTo(50_000);
    }

    @Test
    void transferMovesMoneyBetweenAccounts() {
        UUID asha = createAccountWithBalance("Asha", 10_000);
        UUID ravi = createAccount("Ravi");

        Response r = transfer(asha, ravi, 2_500);

        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("amountPaise").asLong()).isEqualTo(2_500);
        assertThat(balanceOf(asha)).isEqualTo(7_500);
        assertThat(balanceOf(ravi)).isEqualTo(2_500);
        assertThat(ledgerSumOf(asha)).isEqualTo(7_500);
        assertThat(ledgerSumOf(ravi)).isEqualTo(2_500);
    }

    @Test
    void transferThatWouldTakeBalanceBelowZeroIsRefused() {
        UUID asha = createAccountWithBalance("Asha", 1_000);
        UUID ravi = createAccount("Ravi");

        Response r = transfer(asha, ravi, 1_001);

        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balanceOf(asha)).isEqualTo(1_000);
        assertThat(balanceOf(ravi)).isZero();
        assertThat(ledgerSumOf(ravi)).isZero();
    }

    @Test
    void transferOfExactBalanceIsAllowedAndLeavesZero() {
        UUID asha = createAccountWithBalance("Asha", 1_000);
        UUID ravi = createAccount("Ravi");

        assertThat(transfer(asha, ravi, 1_000).status()).isEqualTo(201);
        assertThat(balanceOf(asha)).isZero();
    }

    @Test
    void transferToSameAccountIsRejected() {
        UUID asha = createAccountWithBalance("Asha", 1_000);

        Response r = transfer(asha, asha, 100);

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().get("code").asString()).isEqualTo("SAME_ACCOUNT");
    }

    @Test
    void unknownAccountsReturn404() {
        UUID asha = createAccountWithBalance("Asha", 1_000);
        UUID missing = UUID.randomUUID();

        assertThat(get("/accounts/" + missing).status()).isEqualTo(404);
        assertThat(deposit(missing, 100).status()).isEqualTo(404);
        assertThat(transfer(asha, missing, 100).status()).isEqualTo(404);
        assertThat(transfer(missing, asha, 100).status()).isEqualTo(404);
        assertThat(balanceOf(asha)).isEqualTo(1_000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-100", "100.5", "\"100\"", "null", "100000000001"})
    void invalidAmountsAreRejected(String amount) {
        UUID asha = createAccount("Asha");

        Response r = post("/accounts/" + asha + "/deposits", "{\"amountPaise\": " + amount + "}");

        assertThat(r.status()).isEqualTo(400);
        assertThat(balanceOf(asha)).isZero();
    }

    @Test
    void malformedAccountIdReturns400() {
        assertThat(get("/accounts/not-a-uuid").status()).isEqualTo(400);
    }
}
