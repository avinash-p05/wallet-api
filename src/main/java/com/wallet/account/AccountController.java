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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Tag(name = "Accounts")
@RestController
@RequestMapping("/accounts")
public class AccountController {

    public record CreateAccountRequest(
            @Schema(example = "Asha") @NotBlank @Size(max = 100) String ownerName) {
    }

    public record DepositRequest(
            @Schema(description = "Amount in paise (10000 = ₹100)", example = "10000")
            @NotNull @Positive @Max(Money.MAX_AMOUNT_PAISE) Long amountPaise) {
    }

    private final AccountService accountService;
    private final IdempotentExecutor executor;

    public AccountController(AccountService accountService, IdempotentExecutor executor) {
        this.accountService = accountService;
        this.executor = executor;
    }

    @Operation(summary = "Create an account", description = "New accounts start with a zero balance.")
    @ApiResponse(responseCode = "201", content = @Content(schema = @Schema(implementation = Account.class)))
    @ApiResponse(responseCode = "400", description = "Invalid input",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping
    public ResponseEntity<String> create(
            @Parameter(description = IdempotentExecutor.HEADER_DOC)
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateAccountRequest request) {
        String fingerprint = "POST /accounts|" + request.ownerName();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.CREATED,
                () -> accountService.create(request.ownerName()));
    }

    @Operation(summary = "Get an account and its balance")
    @ApiResponse(responseCode = "200")
    @ApiResponse(responseCode = "404", description = "Account not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/{id}")
    public Account get(@PathVariable UUID id) {
        return accountService.get(id);
    }

    @Operation(summary = "Deposit into an account")
    @ApiResponse(responseCode = "200", description = "Updated account",
            content = @Content(schema = @Schema(implementation = Account.class)))
    @ApiResponse(responseCode = "400", description = "Amount is not a positive whole number of paise",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Account not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/{id}/deposits")
    public ResponseEntity<String> deposit(
            @PathVariable UUID id,
            @Parameter(description = IdempotentExecutor.HEADER_DOC)
            @RequestHeader(name = IdempotentExecutor.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        String fingerprint = "POST /accounts/" + id + "/deposits|" + request.amountPaise();
        return executor.execute(idempotencyKey, fingerprint, HttpStatus.OK,
                () -> accountService.deposit(id, request.amountPaise()));
    }
}
