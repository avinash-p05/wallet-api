package com.wallet.account;

import java.time.Instant;
import java.util.UUID;

public record Account(UUID id, String ownerName, long balancePaise, Instant createdAt) {
}
