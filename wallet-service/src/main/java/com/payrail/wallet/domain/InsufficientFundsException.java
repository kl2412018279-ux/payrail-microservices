package com.payrail.wallet.domain;

import java.math.BigDecimal;
import java.util.UUID;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(UUID walletId, BigDecimal available, BigDecimal requested) {
        super("Wallet " + walletId + " has insufficient balance: available=" + available + ", requested=" + requested);
    }
}