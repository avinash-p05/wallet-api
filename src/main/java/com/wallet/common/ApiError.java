package com.wallet.common;

import io.swagger.v3.oas.annotations.media.Schema;

/** Shape of every error response (RFC 9457 problem details). Used for API documentation. */
@Schema(name = "ApiError")
public record ApiError(
        @Schema(example = "about:blank") String type,
        @Schema(example = "Unprocessable Content") String title,
        @Schema(example = "422") int status,
        @Schema(example = "Source account balance is too low for this transfer") String detail,
        @Schema(description = "Machine-readable error code", example = "INSUFFICIENT_FUNDS") String code) {
}
