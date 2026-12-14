package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.domain.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MemberRepository extends JpaRepository<Member, UUID> {

    // Parameter binding only — no string concatenation, no native SQL.
    Optional<Member> findByUsername(String username);

    boolean existsByUsername(String username);

    List<Member> findByStatus(com.obsidiansecureshield.domain.MembershipStatus status);

    /**
     * Retention policy support: closed, soft-deleted records older than the cutoff.
     * A native query is used deliberately with named parameters to show the safe form.
     */
    @Query(value = "select * from members m where m.deleted = true and m.updated_at < :cutoff",
        nativeQuery = true)
    List<Member> findErasableBefore(@Param("cutoff") Instant cutoff);
}
