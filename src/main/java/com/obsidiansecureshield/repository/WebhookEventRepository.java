package com.obsidiansecureshield.repository;

import com.obsidiansecureshield.domain.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, String> {

    boolean existsByEventId(String eventId);
}
