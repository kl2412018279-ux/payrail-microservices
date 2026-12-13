package com.payrail.wallet.repository;

import com.payrail.wallet.domain.WalletAccount;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletRepository extends JpaRepository<WalletAccount, UUID> {
}