package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.dto.CheckoutRequest;
import com.obsidiansecureshield.dto.LoanResponse;
import com.obsidiansecureshield.service.LoanService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/loans")
public class LoanController {

    private final LoanService loanService;

    public LoanController(LoanService loanService) {
        this.loanService = loanService;
    }

    @PostMapping("/checkout")
    @PreAuthorize("hasAnyRole('LIBRARIAN','ADMIN')")
    public ResponseEntity<LoanResponse> checkout(@Valid @RequestBody CheckoutRequest request) {
        // Idempotency-Key is enforced by IdempotencyFilter for this POST.
        LoanResponse loan = loanService.checkout(request.memberUsername(), request.copyId());
        return ResponseEntity.status(HttpStatus.CREATED).body(loan);
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("isAuthenticated()")
    public LoanResponse returnCopy(@PathVariable UUID id, Authentication authentication) {
        boolean staff = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(authority -> authority.equals("ROLE_LIBRARIAN") || authority.equals("ROLE_ADMIN"));
        return loanService.returnCopy(id, authentication.getName(), staff);
    }
}
