package com.wallet.common;

public final class Money {

    /** Upper bound for a single deposit or transfer: 100 crore rupees, in paise. */
    public static final long MAX_AMOUNT_PAISE = 100_000_000_000L;

    private Money() {
    }
}
