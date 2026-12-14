package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.domain.PaymentStatus;
import com.obsidiansecureshield.domain.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction> findByIdempotencyKey(String idempotencyKey);

    Optional<PaymentTransaction> findByProviderRef(String providerRef);

    List<PaymentTransaction> findByMemberUsernameOrderByCreatedAtDesc(String memberUsername);

    List<PaymentTransaction> findByStatusInAndCreatedAtBetween(Collection<PaymentStatus> statuses,
                                                               Instant from, Instant to);
}
