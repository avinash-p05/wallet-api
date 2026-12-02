package com.wallet.account;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wallet.common.Money;
import com.wallet.idempotency.IdempotentExecutor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/accounts")
public class AccountController {

    public record CreateAccountRequest(@NotBlank @Size(max = 100) String ownerName) {
    }

    public record DepositRequest(@NotNull @Positive @Max(Money.MAX_AMOUNT_PAISE) Long amountPaise) {
    }

    private final AccountService accountService;
    private final IdempotentExecutor executor;

    public AccountController(AccountService accountService, IdempotentExecutor executor) {
        this.accountService = accountService;
        this.executor = executor;
    }

    @PostMapping
    public ResponseEntity<String> create(
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateAccountRequest request) {
        String fingerprint = "POST /accounts|" + request.ownerName();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.CREATED,
                () -> accountService.create(request.ownerName()));
    }

    @GetMapping("/{id}")
    public Account get(@PathVariable UUID id) {
        return accountService.get(id);
    }

    @PostMapping("/{id}/deposits")
    public ResponseEntity<String> deposit(
            @PathVariable UUID id,
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        String fingerprint = "POST /accounts/" + id + "/deposits|" + request.amountPaise();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.OK,
                () -> accountService.deposit(id, request.amountPaise()));
    }
}
