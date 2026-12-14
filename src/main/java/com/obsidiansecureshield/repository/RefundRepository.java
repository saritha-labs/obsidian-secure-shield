package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.domain.Refund;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    List<Refund> findByTransactionIdOrderByCreatedAtDesc(UUID transactionId);

    Optional<Refund> findByProviderRef(String providerRef);
}
