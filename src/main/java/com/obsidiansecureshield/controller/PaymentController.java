package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.dto.ChargeRequest;
import com.obsidiansecureshield.dto.PaymentMethodResponse;
import com.obsidiansecureshield.dto.PaymentResponse;
import com.obsidiansecureshield.dto.RefundRequest;
import com.obsidiansecureshield.dto.RefundResponse;
import com.obsidiansecureshield.dto.TokenizeCardRequest;
import com.obsidiansecureshield.service.CardPaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Card payments. The caller sends a provider token, never a card number, and
 * the charge needs an Idempotency-Key header.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final CardPaymentService cardPaymentService;

    public PaymentController(CardPaymentService cardPaymentService) {
        this.cardPaymentService = cardPaymentService;
    }

    @PostMapping("/methods")
    public ResponseEntity<PaymentMethodResponse> tokenize(Authentication authentication,
                                                          @Valid @RequestBody TokenizeCardRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(cardPaymentService.tokenize(authentication.getName(), request));
    }

    @GetMapping("/methods")
    public List<PaymentMethodResponse> methods(Authentication authentication) {
        return cardPaymentService.methods(authentication.getName());
    }

    @DeleteMapping("/methods/{id}")
    public ResponseEntity<Void> removeMethod(Authentication authentication, @PathVariable UUID id) {
        cardPaymentService.removeMethod(authentication.getName(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> charge(
        Authentication authentication,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody ChargeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(cardPaymentService.charge(authentication.getName(), request, idempotencyKey));
    }

    @GetMapping
    public List<PaymentResponse> history(Authentication authentication) {
        return cardPaymentService.history(authentication.getName());
    }

    @GetMapping("/{id}")
    public PaymentResponse get(Authentication authentication, @PathVariable UUID id) {
        return cardPaymentService.get(authentication.getName(), id);
    }

    @PostMapping("/{id}/confirm")
    public PaymentResponse confirm(Authentication authentication, @PathVariable UUID id,
                                   @RequestParam(value = "challengeToken", required = false) String challengeToken) {
        return cardPaymentService.confirm(authentication.getName(), id, challengeToken);
    }

    @PostMapping("/{id}/refunds")
    @PreAuthorize("hasAnyRole('LIBRARIAN','ADMIN')")
    public ResponseEntity<RefundResponse> refund(@PathVariable UUID id,
                                                 @Valid @RequestBody RefundRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cardPaymentService.refund(id,
            Money.of(request.amount(), request.currency()), request.reason()));
    }
}
