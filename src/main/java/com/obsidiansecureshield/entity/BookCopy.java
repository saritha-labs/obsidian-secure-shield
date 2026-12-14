package com.obsidiansecureshield.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "book_copies")
public class BookCopy {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false)
    private boolean available = true;

    protected BookCopy() {
    }

    public BookCopy(String title) {
        this.title = title;
    }

    public void checkOut() {
        if (!available) {
            throw new IllegalStateException("Copy is already on loan");
        }
        this.available = false;
    }

    public void checkIn() {
        this.available = true;
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public boolean isAvailable() {
        return available;
    }
}
