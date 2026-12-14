package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.domain.PaymentMethod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentMethodRepository extends JpaRepository<PaymentMethod, UUID> {

    List<PaymentMethod> findByMemberUsernameAndActiveTrueOrderByCreatedAtDesc(String memberUsername);

    Optional<PaymentMethod> findByIdAndMemberUsername(UUID id, String memberUsername);

    Optional<PaymentMethod> findByMemberUsernameAndFingerprint(String memberUsername, String fingerprint);
}
