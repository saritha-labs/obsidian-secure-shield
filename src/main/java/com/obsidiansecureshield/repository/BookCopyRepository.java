package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.entity.BookCopy;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BookCopyRepository extends JpaRepository<BookCopy, UUID> {

    /**
     * Pessimistic write lock (SELECT ... FOR UPDATE) so two concurrent checkouts
     * cannot both take the last copy. Lock ordering is consistent: the copy is
     * locked before the loan row is inserted.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BookCopy c where c.id = :id and c.available = true")
    Optional<BookCopy> lockAvailableCopy(@Param("id") UUID id);
}
