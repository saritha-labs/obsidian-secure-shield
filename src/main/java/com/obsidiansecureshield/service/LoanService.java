package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.dto.LoanResponse;
import com.obsidiansecureshield.entity.BookCopy;
import com.obsidiansecureshield.entity.Loan;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.repository.BookCopyRepository;
import com.obsidiansecureshield.repository.LoanRepository;
import com.obsidiansecureshield.repository.MemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Checkout keeps the security check and the mutation in one transaction and
 * takes a pessimistic lock on the copy, so the last copy cannot be double-issued
 * (no TOCTOU, consistent lock order: copy first, then loan insert).
 */
@Service
public class LoanService {

    private static final int MAX_BOOKS = 5;
    private static final Money FINE_LIMIT = Money.of(new BigDecimal("10.00"), "USD");

    private final MemberRepository memberRepository;
    private final BookCopyRepository bookCopyRepository;
    private final LoanRepository loanRepository;
    private final AuditService auditService;

    public LoanService(MemberRepository memberRepository, BookCopyRepository bookCopyRepository,
                       LoanRepository loanRepository, AuditService auditService) {
        this.memberRepository = memberRepository;
        this.bookCopyRepository = bookCopyRepository;
        this.loanRepository = loanRepository;
        this.auditService = auditService;
    }

    @Transactional
    public LoanResponse checkout(String memberUsername, UUID copyId) {
        Member member = memberRepository.findByUsername(memberUsername)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
        BookCopy copy = bookCopyRepository.lockAvailableCopy(copyId)
            .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Copy is not available"));
        long activeLoans = loanRepository.countByMemberIdAndReturnedFalse(member.getId());
        if (!member.canBorrow((int) activeLoans, MAX_BOOKS, FINE_LIMIT)) {
            throw new ApiException(HttpStatus.CONFLICT, "Member is not allowed to borrow");
        }
        copy.checkOut();
        Loan loan = loanRepository.save(new Loan(member.getId(), copy.getId()));
        bookCopyRepository.save(copy);
        auditService.record("LOAN_CREATED", member.getUsername() + " <- " + copy.getTitle());
        return new LoanResponse(loan.getId(), copy.getTitle(), loan.getBorrowedAt(), loan.getDueAt(), false);
    }

    @Transactional
    public LoanResponse returnCopy(UUID loanId, String requestingUsername, boolean staff) {
        Loan loan = loanRepository.findById(loanId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Loan not found"));
        BookCopy copy = bookCopyRepository.findById(loan.getCopyId())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Copy not found"));
        if (!staff) {
            String owner = memberRepository.findById(loan.getMemberId())
                .map(Member::getUsername)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
            if (!owner.equals(requestingUsername)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "You can only return your own loans");
            }
        }
        loan.markReturned();
        copy.checkIn();
        loanRepository.save(loan);
        bookCopyRepository.save(copy);
        return new LoanResponse(loan.getId(), copy.getTitle(), loan.getBorrowedAt(), loan.getDueAt(), true);
    }

    @Transactional(readOnly = true)
    public List<LoanResponse> loansOf(String username) {
        Member member = memberRepository.findByUsername(username)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
        return loanRepository.findByMemberIdOrderByBorrowedAtDesc(member.getId()).stream()
            .map(loan -> {
                String title = bookCopyRepository.findById(loan.getCopyId())
                    .map(BookCopy::getTitle).orElse("Unknown");
                return new LoanResponse(loan.getId(), title, loan.getBorrowedAt(),
                    loan.getDueAt(), loan.isReturned());
            })
            .toList();
    }
}
