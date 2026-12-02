package com.wallet.transfer;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.wallet.common.Money;
import com.wallet.idempotency.IdempotentExecutor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@RestController
public class TransferController {

    public record TransferRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @NotNull @Positive @Max(Money.MAX_AMOUNT_PAISE) Long amountPaise) {
    }

    private final TransferService transferService;
    private final IdempotentExecutor executor;

    public TransferController(TransferService transferService, IdempotentExecutor executor) {
        this.transferService = transferService;
        this.executor = executor;
    }

    @PostMapping("/transfers")
    public ResponseEntity<String> transfer(
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        String fingerprint = "POST /transfers|" + request.fromAccountId() + "|" + request.toAccountId()
                + "|" + request.amountPaise();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.CREATED,
                () -> transferService.transfer(request.fromAccountId(), request.toAccountId(), request.amountPaise()));
    }
}
