package com.wallet.account;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wallet.account.LedgerRepository.EntryType;
import com.wallet.common.ApiException;

/*
 * Write methods use Propagation.MANDATORY: they must join the transaction opened by
 * IdempotentExecutor, so the stored idempotency record commits or rolls back together
 * with the money movement. ApiException is always raised before any write, so it is
 * excluded from rollback: a refused request can still be recorded under its key.
 */
@Service
public class AccountService {

    private final AccountRepository accounts;
    private final LedgerRepository ledger;

    public AccountService(AccountRepository accounts, LedgerRepository ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
    public Account create(String ownerName) {
        return accounts.create(ownerName.strip());
    }

    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
    public Account deposit(UUID accountId, long amountPaise) {
        Account updated = accounts.adjustBalance(accountId, amountPaise)
                .orElseThrow(() -> ApiException.notFound("Account"));
        ledger.record(accountId, EntryType.DEPOSIT, amountPaise, null);
        return updated;
    }

    @Transactional(readOnly = true)
    public Account get(UUID accountId) {
        return accounts.findById(accountId).orElseThrow(() -> ApiException.notFound("Account"));
    }
}
