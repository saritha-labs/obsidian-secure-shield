package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.entity.Loan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LoanRepository extends JpaRepository<Loan, UUID> {

    long countByMemberIdAndReturnedFalse(UUID memberId);

    List<Loan> findByMemberIdOrderByBorrowedAtDesc(UUID memberId);
}
