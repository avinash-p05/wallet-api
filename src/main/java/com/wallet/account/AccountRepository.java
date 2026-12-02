package com.wallet.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private static final String COLUMNS = "id, owner_name, balance_paise, created_at";

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Account create(String ownerName) {
        return jdbc.sql("INSERT INTO accounts (owner_name) VALUES (:ownerName) RETURNING " + COLUMNS)
                .param("ownerName", ownerName)
                .query(AccountRepository::map)
                .single();
    }

    public Optional<Account> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM accounts WHERE id = :id")
                .param("id", id)
                .query(AccountRepository::map)
                .optional();
    }

    /**
     * Row-locks both accounts. Locks are always taken in primary-key order, so two
     * transfers between the same pair of accounts in opposite directions cannot deadlock.
     */
    public List<Account> lockForUpdate(UUID first, UUID second) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM accounts WHERE id IN (:first, :second) ORDER BY id FOR UPDATE")
                .param("first", first)
                .param("second", second)
                .query(AccountRepository::map)
                .list();
    }

    /** Adds a signed amount to the balance and returns the updated account, if it exists. */
    public Optional<Account> adjustBalance(UUID id, long deltaPaise) {
        return jdbc.sql("UPDATE accounts SET balance_paise = balance_paise + :delta, updated_at = now() "
                        + "WHERE id = :id RETURNING " + COLUMNS)
                .param("delta", deltaPaise)
                .param("id", id)
                .query(AccountRepository::map)
                .optional();
    }

    private static Account map(ResultSet rs, int rowNum) throws SQLException {
        return new Account(
                rs.getObject("id", UUID.class),
                rs.getString("owner_name"),
                rs.getLong("balance_paise"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
