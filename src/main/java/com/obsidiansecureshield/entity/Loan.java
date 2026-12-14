package com.obsidiansecureshield.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "loans")
public class Loan {

    @Id
    private UUID id = UUID.randomUUID();

    private UUID memberId;
    private UUID copyId;
    private Instant borrowedAt = Instant.now();
    private LocalDate dueAt = LocalDate.now().plusDays(21);
    private boolean returned;

    protected Loan() {
    }

    public Loan(UUID memberId, UUID copyId) {
        this.memberId = memberId;
        this.copyId = copyId;
    }

    public void markReturned() {
        this.returned = true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMemberId() {
        return memberId;
    }

    public UUID getCopyId() {
        return copyId;
    }

    public Instant getBorrowedAt() {
        return borrowedAt;
    }

    public LocalDate getDueAt() {
        return dueAt;
    }

    public boolean isReturned() {
        return returned;
    }
}
