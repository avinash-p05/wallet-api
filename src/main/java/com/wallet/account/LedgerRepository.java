package com.wallet.account;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only record of every balance change. */
@Repository
public class LedgerRepository {

    public enum EntryType { DEPOSIT, TRANSFER_IN, TRANSFER_OUT }

    private final JdbcClient jdbc;

    public LedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID accountId, EntryType type, long signedAmountPaise, UUID transferId) {
        jdbc.sql("INSERT INTO ledger_entries (account_id, entry_type, amount_paise, transfer_id) "
                        + "VALUES (:accountId, :type, :amount, :transferId)")
                .param("accountId", accountId)
                .param("type", type.name())
                .param("amount", signedAmountPaise)
                .param("transferId", transferId)
                .update();
    }
}
