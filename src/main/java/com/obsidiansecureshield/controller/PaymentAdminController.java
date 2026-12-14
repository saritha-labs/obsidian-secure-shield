package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.dto.ReconciliationResponse;
import com.obsidiansecureshield.service.CardPaymentService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Finance view: compare the internal ledger with the provider settlement report.
 */
@RestController
@RequestMapping("/api/v1/admin/payments")
@PreAuthorize("hasRole('ADMIN')")
public class PaymentAdminController {

    private final CardPaymentService cardPaymentService;

    public PaymentAdminController(CardPaymentService cardPaymentService) {
        this.cardPaymentService = cardPaymentService;
    }

    @GetMapping("/reconciliation")
    public ReconciliationResponse reconciliation(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return cardPaymentService.reconcile(from, to);
    }
}
