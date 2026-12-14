package com.obsidiansecureshield.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Durable replay guard for provider webhooks. The event id is the primary key,
 * so a duplicated delivery is ignored even after a restart or across instances.
 */
@Entity
@Table(name = "payment_webhook_events")
public class WebhookEvent {

    @Id
    @Column(name = "event_id", length = 100)
    private String eventId;

    @Column(nullable = false, length = 60)
    private String type;

    @Column(nullable = false)
    private Instant receivedAt;

    protected WebhookEvent() {
        // for JPA
    }

    public WebhookEvent(String eventId, String type) {
        this.eventId = eventId;
        this.type = type;
        this.receivedAt = Instant.now();
    }

    public String getEventId() {
        return eventId;
    }

    public String getType() {
        return type;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
