package com.wallet.transfer;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.wallet.common.ApiError;
import com.wallet.common.Money;
import com.wallet.idempotency.IdempotentExecutor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Tag(name = "Transfers")
@RestController
public class TransferController {

    public record TransferRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @Schema(description = "Amount in paise (2500 = ₹25)", example = "2500")
            @NotNull @Positive @Max(Money.MAX_AMOUNT_PAISE) Long amountPaise) {
    }

    private final TransferService transferService;
    private final IdempotentExecutor executor;

    public TransferController(TransferService transferService, IdempotentExecutor executor) {
        this.transferService = transferService;
        this.executor = executor;
    }

    @Operation(summary = "Transfer money between two accounts",
            description = "Atomic: either both balances change or neither does. "
                    + "Refused if it would take the source balance below zero.")
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = Transfer.class)))
    @ApiResponse(responseCode = "400", description = "Invalid input, or source and destination are the same",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Source or destination account not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "422",
            description = "`INSUFFICIENT_FUNDS`, or `IDEMPOTENCY_KEY_REUSED` for a different request",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/transfers")
    public ResponseEntity<String> transfer(
            @Parameter(description = IdempotentExecutor.HEADER_DOC)
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        String fingerprint = "POST /transfers|" + request.fromAccountId() + "|" + request.toAccountId()
                + "|" + request.amountPaise();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.CREATED,
                () -> transferService.transfer(request.fromAccountId(), request.toAccountId(), request.amountPaise()));
    }
}
