package com.payrail.wallet.service;

import com.payrail.wallet.domain.WalletAccount;
import com.payrail.wallet.repository.WalletRepository;
import java.math.BigDecimal;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private final WalletRepository walletRepository;

    public WalletService(WalletRepository walletRepository) {
        this.walletRepository = walletRepository;
    }

    @Transactional(readOnly = true)
    public WalletAccount getWallet(UUID walletId) {
        return walletRepository.findById(walletId)
                .orElseThrow(() -> new NoSuchElementException("Wallet not found: " + walletId));
    }

    @Transactional
    public WalletAccount createWallet(String ownerName, String currency, BigDecimal initialBalance) {
        WalletAccount wallet = new WalletAccount(UUID.randomUUID(), ownerName, currency, initialBalance);
        return walletRepository.save(wallet);
    }

    @Transactional
    public WalletAccount debit(UUID walletId, BigDecimal amount) {
        WalletAccount wallet = getWallet(walletId);
        wallet.debit(amount);
        return walletRepository.saveAndFlush(wallet);
    }

    @Transactional
    public WalletAccount credit(UUID walletId, BigDecimal amount) {
        WalletAccount wallet = getWallet(walletId);
        wallet.credit(amount);
        return walletRepository.saveAndFlush(wallet);
    }
}