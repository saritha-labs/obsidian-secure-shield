package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.dto.CreateMemberRequest;
import com.obsidiansecureshield.dto.LoanResponse;
import com.obsidiansecureshield.dto.MemberProfileResponse;
import com.obsidiansecureshield.dto.MemberSummaryResponse;
import com.obsidiansecureshield.dto.PaymentRequest;
import com.obsidiansecureshield.service.LoanService;
import com.obsidiansecureshield.service.MemberService;
import com.obsidiansecureshield.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/members")
public class MemberController {

    private final MemberService memberService;
    private final PaymentService paymentService;
    private final LoanService loanService;

    public MemberController(MemberService memberService, PaymentService paymentService,
                            LoanService loanService) {
        this.memberService = memberService;
        this.paymentService = paymentService;
        this.loanService = loanService;
    }

    @GetMapping("/me")
    public MemberProfileResponse me(Authentication authentication) {
        return memberService.profile(authentication.getName());
    }

    @GetMapping("/me/loans")
    public List<LoanResponse> myLoans(Authentication authentication) {
        return loanService.loansOf(authentication.getName());
    }

    /**
     * Object ownership: @PostAuthorize compares the returned resource with the
     * authenticated principal. Staff roles may read any member.
     */
    @GetMapping("/{username}")
    @PostAuthorize("returnObject.username() == authentication.name or hasAnyRole('LIBRARIAN','ADMIN')")
    public MemberProfileResponse byUsername(@PathVariable String username) {
        return memberService.profile(username);
    }

    /**
     * @PostFilter removes suspended rows for librarians; administrators see all.
     * The filter runs over the DTO list produced by the service.
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('LIBRARIAN','ADMIN')")
    @PostFilter("hasRole('ADMIN') or !filterObject.suspended()")
    public List<MemberSummaryResponse> list() {
        return memberService.listAll();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MemberProfileResponse> create(@Valid @RequestBody CreateMemberRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(memberService.create(request));
    }

    @PostMapping("/{username}/fines/payments")
    @PreAuthorize("hasAnyRole('LIBRARIAN','ADMIN')")
    public MemberProfileResponse payFine(@PathVariable String username,
                                         @Valid @RequestBody PaymentRequest request) {
        return paymentService.pay(username, Money.of(request.amount(), request.currency()));
    }

    @DeleteMapping("/{username}")
    @PreAuthorize("hasRole('ADMIN') or #username == authentication.name")
    public ResponseEntity<MemberProfileResponse> erase(@PathVariable String username) {
        memberService.erase(username);
        return ResponseEntity.noContent().build();
    }
}
