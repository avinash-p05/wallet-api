package com.wallet.transfer;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wallet.account.Account;
import com.wallet.account.AccountRepository;
import com.wallet.account.LedgerRepository;
import com.wallet.account.LedgerRepository.EntryType;
import com.wallet.common.ApiException;

@Service
public class TransferService {

    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final JdbcClient jdbc;

    public TransferService(AccountRepository accounts, LedgerRepository ledger, JdbcClient jdbc) {
        this.accounts = accounts;
        this.ledger = ledger;
        this.jdbc = jdbc;
    }

    /**
     * Moves money between two accounts atomically.
     * <ol>
     *   <li>Lock both account rows (in id order, so concurrent transfers cannot deadlock).</li>
     *   <li>Check the balance while holding the lock, so two concurrent transfers can never
     *       both spend the same money.</li>
     *   <li>Debit, credit, then write the transfer and its two ledger entries.</li>
     * </ol>
     * Every check runs before the first write (see AccountService for why that matters).
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
    public Transfer transfer(UUID fromId, UUID toId, long amountPaise) {
        if (fromId.equals(toId)) {
            throw ApiException.badRequest("SAME_ACCOUNT", "Cannot transfer to the same account");
        }

        List<Account> locked = accounts.lockForUpdate(fromId, toId);
        Account from = locked.stream().filter(a -> a.id().equals(fromId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Source account"));
        locked.stream().filter(a -> a.id().equals(toId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Destination account"));

        if (from.balancePaise() < amountPaise) {
            throw ApiException.insufficientFunds();
        }

        accounts.adjustBalance(fromId, -amountPaise);
        accounts.adjustBalance(toId, amountPaise);

        Transfer transfer = jdbc.sql("INSERT INTO transfers (from_account_id, to_account_id, amount_paise) "
                        + "VALUES (:from, :to, :amount) "
                        + "RETURNING id, from_account_id, to_account_id, amount_paise, created_at")
                .param("from", fromId)
                .param("to", toId)
                .param("amount", amountPaise)
                .query(TransferService::map)
                .single();

        ledger.record(fromId, EntryType.TRANSFER_OUT, -amountPaise, transfer.id());
        ledger.record(toId, EntryType.TRANSFER_IN, amountPaise, transfer.id());
        return transfer;
    }

    private static Transfer map(ResultSet rs, int rowNum) throws SQLException {
        return new Transfer(
                rs.getObject("id", UUID.class),
                rs.getObject("from_account_id", UUID.class),
                rs.getObject("to_account_id", UUID.class),
                rs.getLong("amount_paise"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
