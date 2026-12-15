package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.entity.BookCopy
import com.obsidiansecureshield.entity.Loan
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.repository.BookCopyRepository
import com.obsidiansecureshield.repository.LoanRepository
import com.obsidiansecureshield.repository.MemberRepository
import org.springframework.http.HttpStatus
import spock.lang.Specification

class LoanServiceSpec extends Specification {

    private static final String HASH = "x" * 60

    private final MemberRepository memberRepository = Mock()
    private final BookCopyRepository bookCopyRepository = Mock()
    private final LoanRepository loanRepository = Mock()
    private final AuditService auditService = Mock()

    private final LoanService service = new LoanService(memberRepository, bookCopyRepository,
        loanRepository, auditService)

    private Member member(String username = "alice") {
        Member.restoreForDemo(username, HASH, "Alice", BigDecimal.ZERO)
    }

    def "checkout marks the copy unavailable and saves the loan"() {
        given:
        def alice = member()
        def copy = new BookCopy("Secure Systems Design")

        when:
        def result = service.checkout("alice", copy.id)

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        bookCopyRepository.lockAvailableCopy(copy.id) >> Optional.of(copy)
        loanRepository.countByMemberIdAndReturnedFalse(alice.id) >> 0L
        1 * loanRepository.save(_) >> { Loan loan -> loan }
        1 * bookCopyRepository.save(copy)
        1 * auditService.record("LOAN_CREATED", _)
        !copy.available
        result.title() == "Secure Systems Design"
        result.returned() == false
    }

    def "checkout of an unknown member is 404"() {
        when:
        service.checkout("ghost", UUID.randomUUID())

        then:
        memberRepository.findByUsername("ghost") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "checkout of a copy on loan is 409"() {
        given:
        def alice = member()

        when:
        service.checkout("alice", UUID.randomUUID())

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        bookCopyRepository.lockAvailableCopy(_) >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a suspended member cannot check out a copy"() {
        given:
        def alice = member()
        alice.suspend("fraud")
        def copy = new BookCopy("Threat Modeling")

        when:
        service.checkout("alice", copy.id)

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        bookCopyRepository.lockAvailableCopy(copy.id) >> Optional.of(copy)
        loanRepository.countByMemberIdAndReturnedFalse(alice.id) >> 0L
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
        0 * bookCopyRepository.save(_)
    }

    def "a member at the borrowing limit is refused"() {
        given:
        def alice = member()
        def copy = new BookCopy("Spring Security in Action")

        when:
        service.checkout("alice", copy.id)

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        bookCopyRepository.lockAvailableCopy(copy.id) >> Optional.of(copy)
        loanRepository.countByMemberIdAndReturnedFalse(alice.id) >> 5L
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "staff can return any loan"() {
        given:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())
        def copy = new BookCopy("Secure Systems Design")

        when:
        def result = service.returnCopy(loan.id, "librarian", true)

        then:
        loanRepository.findById(loan.id) >> Optional.of(loan)
        bookCopyRepository.findById(loan.copyId) >> Optional.of(copy)
        1 * loanRepository.save(loan)
        1 * bookCopyRepository.save(copy)
        result.returned()
        loan.returned
        copy.available
    }

    def "a member cannot return someone else's loan"() {
        given:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())
        def owner = member("bob")

        when:
        service.returnCopy(loan.id, "alice", false)

        then:
        loanRepository.findById(loan.id) >> Optional.of(loan)
        bookCopyRepository.findById(loan.copyId) >> Optional.of(new BookCopy("Book"))
        memberRepository.findById(loan.memberId) >> Optional.of(owner)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.FORBIDDEN
    }

    def "a member can return their own loan"() {
        given:
        def alice = member()
        def loan = new Loan(alice.id, UUID.randomUUID())

        when:
        def result = service.returnCopy(loan.id, "alice", false)

        then:
        loanRepository.findById(loan.id) >> Optional.of(loan)
        bookCopyRepository.findById(loan.copyId) >> Optional.of(new BookCopy("Book"))
        memberRepository.findById(alice.id) >> Optional.of(alice)
        result.returned()
    }

    def "return of a missing loan is 404"() {
        when:
        service.returnCopy(UUID.randomUUID(), "alice", true)

        then:
        loanRepository.findById(_) >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "return of a missing copy is 404"() {
        given:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())

        when:
        service.returnCopy(loan.id, "alice", true)

        then:
        loanRepository.findById(loan.id) >> Optional.of(loan)
        bookCopyRepository.findById(loan.copyId) >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "return of a missing member is 404"() {
        given:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())

        when:
        service.returnCopy(loan.id, "alice", false)

        then:
        loanRepository.findById(loan.id) >> Optional.of(loan)
        bookCopyRepository.findById(loan.copyId) >> Optional.of(new BookCopy("Book"))
        memberRepository.findById(loan.memberId) >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "loansOf for an unknown member is 404"() {
        when:
        service.loansOf("ghost")

        then:
        memberRepository.findByUsername("ghost") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "loansOf maps each loan to a response with the copy title"() {
        given:
        def alice = member()
        def copy = new BookCopy("Threat Modeling")
        def loan = new Loan(alice.id, copy.id)

        when:
        def list = service.loansOf("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        loanRepository.findByMemberIdOrderByBorrowedAtDesc(alice.id) >> [loan]
        bookCopyRepository.findById(copy.id) >> Optional.of(copy)
        list.size() == 1
        list[0].title() == "Threat Modeling"
    }
}
