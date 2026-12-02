package com.wallet.transfer;

import java.time.Instant;
import java.util.UUID;

public record Transfer(UUID id, UUID fromAccountId, UUID toAccountId, long amountPaise, Instant createdAt) {
}
