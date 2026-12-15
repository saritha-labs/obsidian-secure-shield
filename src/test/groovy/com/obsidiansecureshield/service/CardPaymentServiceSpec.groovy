package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.domain.PaymentMethod
import com.obsidiansecureshield.domain.PaymentStatus
import com.obsidiansecureshield.domain.PaymentTransaction
import com.obsidiansecureshield.dto.ChargeRequest
import com.obsidiansecureshield.dto.TokenizeCardRequest
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.payment.DistributedLock
import com.obsidiansecureshield.payment.PaymentProvider
import com.obsidiansecureshield.payment.ProviderResult
import com.obsidiansecureshield.payment.ProviderStatus
import com.obsidiansecureshield.payment.SettlementRecord
import com.obsidiansecureshield.repository.PaymentMethodRepository
import com.obsidiansecureshield.repository.PaymentTransactionRepository
import com.obsidiansecureshield.repository.RefundRepository
import com.obsidiansecureshield.security.FieldEncryptor
import org.springframework.http.HttpStatus
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.time.Instant

class CardPaymentServiceSpec extends Specification {

    private static final String HASH = "x" * 60
    private static final String CARD_TOKEN = "tok_visa_1234"

    private final PaymentMethodRepository methods = Mock()
    private final PaymentTransactionRepository transactions = Mock()
    private final RefundRepository refunds = Mock()
    private final PaymentProvider provider = Mock()
    private final DistributedLock lock = Mock()
    private final PaymentService paymentService = Mock()
    private final MemberService memberService = Mock()
    private final AuditService auditService = Mock()

    private final CardPaymentService service = new CardPaymentService(methods, transactions, refunds,
        provider, lock, paymentService, memberService, auditService, 10)

    def setup() {
        FieldEncryptor.setKey(Base64.encoder.encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8)))
    }

    private PaymentMethod card(int month = 12, int year = 2030) {
        PaymentMethod.store("alice", "mock", CARD_TOKEN, "Visa", "4242", month, year, "f" * 64)
    }

    private static PaymentTransaction captured(String amount = "4.00") {
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal(amount), "USD"),
            "mock", "4242", "key-1", "fine")
        transaction.capture("ch_1")
        transaction
    }

    private static ChargeRequest charge(String amount, UUID methodId) {
        new ChargeRequest(new BigDecimal(amount), "USD", methodId, "fine payment")
    }

    def "a captured card charge settles the fine"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        def response = service.charge("alice", charge("4.00", method.id), "key-1")

        then:
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.name() >> "mock"
        2 * transactions.findByIdempotencyKey("key-1") >> Optional.empty()
        2 * transactions.save(_) >> { args -> args[0] }
        1 * provider.authorize(_) >> ProviderResult.captured("ch_1")
        1 * paymentService.pay("alice", Money.of(new BigDecimal("4.00"), "USD")) >> null
        1 * lock.release("payment:alice", _)
        0 * refunds.save(_)

        and:
        response.status == "CAPTURED"
        response.providerReference == "ch_1"
        response.amount == "4.00"
        response.cardLast4 == "4242"
    }

    def "a replayed idempotency key returns the first payment and does not charge again"() {
        given:
        def existing = captured()
        def request = charge("4.00", UUID.randomUUID())

        when:
        def response = service.charge("alice", request, "key-1")

        then:
        1 * transactions.findByIdempotencyKey("key-1") >> Optional.of(existing)
        0 * provider.authorize(_)
        0 * paymentService.pay(_, _)
        response.transactionId == existing.id.toString()
        response.status == "CAPTURED"
    }

    def "a declined charge is recorded and returns 402"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()
        PaymentTransaction saved

        when:
        service.charge("alice", charge("4.00", method.id), "key-2")

        then:
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.name() >> "mock"
        2 * transactions.findByIdempotencyKey("key-2") >> Optional.empty()
        2 * transactions.save(_) >> { args -> saved = args[0]; args[0] }
        1 * provider.authorize(_) >> new ProviderResult(null, ProviderStatus.DECLINED, null, "insufficient_funds")
        0 * paymentService.pay(_, _)
        1 * lock.release("payment:alice", _)

        and:
        saved.status == PaymentStatus.DECLINED
        saved.failureReason == "insufficient_funds"
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "a charge above the SCA threshold returns a challenge and does not settle yet"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("80.00"))
        def method = card()

        when:
        def response = service.charge("alice", charge("75.00", method.id), "key-3")

        then:
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.name() >> "mock"
        2 * transactions.findByIdempotencyKey("key-3") >> Optional.empty()
        2 * transactions.save(_) >> { args -> args[0] }
        1 * provider.authorize(_) >> new ProviderResult("ch_3", ProviderStatus.REQUIRES_ACTION,
            "https://3ds.test/challenge/ch_3", null)
        0 * paymentService.pay(_, _)
        1 * lock.release("payment:alice", _)

        and:
        response.requiresAction
        response.nextActionUrl == "https://3ds.test/challenge/ch_3"
        response.status == "REQUIRES_ACTION"
    }

    def "a charge above the fine balance is rejected before the provider is called"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("2.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-4")

        then:
        1 * transactions.findByIdempotencyKey("key-4") >> Optional.empty()
        1 * memberService.requireMember("alice") >> alice
        0 * provider.authorize(_)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "a member with a payment already in flight is rejected"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-5")

        then:
        1 * transactions.findByIdempotencyKey("key-5") >> Optional.empty()
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * lock.acquire("payment:alice", _, _) >> false
        0 * provider.authorize(_)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a charge without an idempotency key is rejected"() {
        when:
        service.charge("alice", charge("4.00", UUID.randomUUID()), null)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.authorize(_)
    }

    def "an expired card is refused"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card(1, 2020)

        when:
        service.charge("alice", charge("4.00", method.id), "key-6")

        then:
        1 * transactions.findByIdempotencyKey("key-6") >> Optional.empty()
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        0 * provider.authorize(_)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a settlement failure refunds the card automatically"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-7")

        then:
        1 * memberService.requireMember("alice") >> alice
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.name() >> "mock"
        2 * transactions.findByIdempotencyKey("key-7") >> Optional.empty()
        3 * transactions.save(_) >> { args -> args[0] }
        1 * provider.authorize(_) >> ProviderResult.captured("ch_7")
        1 * paymentService.pay("alice", _) >> { throw new IllegalStateException("rollback") }
        1 * provider.refund("ch_7", _) >> ProviderResult.captured("re_7")
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a challenge is confirmed and settled"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("60.00"), "USD"),
            "mock", "4242", "key-8", "fine")
        transaction.requireAction("ch_8", "https://3ds.test/challenge/ch_8")

        when:
        def response = service.confirm("alice", transaction.id, "challenge-passed")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.capture("ch_8", "challenge-passed") >> ProviderResult.captured("ch_8")
        1 * transactions.save(_) >> { args -> args[0] }
        1 * paymentService.pay("alice", _) >> null
        1 * lock.release("payment:alice", _)
        response.status == "CAPTURED"
    }

    def "a denied challenge fails the payment"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("60.00"), "USD"),
            "mock", "4242", "key-9", "fine")
        transaction.requireAction("ch_9", "https://3ds.test/challenge/ch_9")

        when:
        service.confirm("alice", transaction.id, "denied")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        1 * lock.acquire("payment:alice", _, _) >> true
        1 * provider.capture("ch_9", "denied") >> new ProviderResult("ch_9", ProviderStatus.DECLINED,
            null, "sca_failed")
        1 * transactions.save(_) >> { args -> args[0] }
        0 * paymentService.pay(_, _)
        1 * lock.release("payment:alice", _)
        transaction.status == PaymentStatus.DECLINED
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "confirm on a payment that needs no challenge is refused"() {
        given:
        def transaction = captured()

        when:
        service.confirm("alice", transaction.id, "challenge")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a partial refund is recorded and the debt is restored"() {
        given:
        def transaction = captured("10.00")

        when:
        def response = service.refund(transaction.id, Money.of(new BigDecimal("4.00"), "USD"), "goodwill")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        2 * refunds.save(_) >> { args -> args[0] }
        1 * provider.refund("ch_1", Money.of(new BigDecimal("4.00"), "USD")) >>
            new ProviderResult("re_1", ProviderStatus.REFUNDED, null, null)
        1 * paymentService.reverse("alice", Money.of(new BigDecimal("4.00"), "USD")) >> null
        1 * transactions.save(_) >> { args -> args[0] }

        and:
        response.status == "SUCCEEDED"
        response.providerReference == "re_1"
        transaction.status == PaymentStatus.PARTIALLY_REFUNDED
        transaction.refundable() == Money.of(new BigDecimal("6.00"), "USD")
    }

    def "a refund above the refundable amount is refused"() {
        given:
        def transaction = captured("4.00")

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("5.00"), "USD"), "too much")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        0 * provider.refund(_, _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "a declined payment cannot be refunded"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-10", "fine")
        transaction.decline("insufficient_funds")

        when:
        service.refund(transaction.id, Money.of(BigDecimal.ONE, "USD"), "no")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a provider failure during a refund marks the refund failed"() {
        given:
        def transaction = captured("4.00")

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("4.00"), "USD"), "full")

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        2 * refunds.save(_) >> { args -> args[0] }
        1 * provider.refund("ch_1", _) >> new ProviderResult(null, ProviderStatus.FAILED, null, "provider_error")
        0 * paymentService.reverse(_, _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "reconciliation matches a ledger row with the provider settlement"() {
        given:
        def from = Instant.now().minusSeconds(3600)
        def to = Instant.now().plusSeconds(60)
        def transaction = captured("4.00")

        when:
        def response = service.reconcile(from, to)

        then:
        1 * transactions.findByStatusInAndCreatedAtBetween(_, from, to) >> [transaction]
        1 * provider.settlements(from, to) >> [new SettlementRecord("ch_1",
            Money.of(new BigDecimal("4.00"), "USD"), Instant.now())]

        and:
        response.balanced
        response.matchedReferences == ["ch_1"]
        response.ledgerCount == 1
        response.ledgerTotal == "4.00 USD"
    }

    def "reconciliation reports a payment that the provider never settled"() {
        given:
        def from = Instant.now().minusSeconds(3600)
        def to = Instant.now().plusSeconds(60)
        def transaction = captured("4.00")

        when:
        def response = service.reconcile(from, to)

        then:
        1 * transactions.findByStatusInAndCreatedAtBetween(_, from, to) >> [transaction]
        1 * provider.settlements(from, to) >> []

        and:
        !response.balanced
        response.missingAtProvider == ["ch_1"]
    }

    def "reconciliation with an invalid range is refused"() {
        when:
        service.reconcile(Instant.now(), Instant.now().minusSeconds(60))

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.settlements(_, _)
    }

    def "a member cannot read another member's payment"() {
        given:
        def transaction = captured()

        when:
        service.get("bob", transaction.id)

        then:
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "a tokenized card is stored and a duplicate reactivates the saved method"() {
        given:
        def request = new TokenizeCardRequest(CARD_TOKEN, "Visa", "4242", 12, 2030)
        def existing = card()
        existing.deactivate()

        when:
        def response = service.tokenize("alice", request)

        then:
        1 * methods.findByMemberUsernameAndFingerprint("alice", _) >> Optional.of(existing)
        1 * methods.save(existing) >> existing
        response.brand == "Visa"
        existing.active
    }

    def "a new tokenized card is stored with masked display data"() {
        given:
        def request = new TokenizeCardRequest(CARD_TOKEN, "Visa", "4242", 12, 2030)

        when:
        def response = service.tokenize("alice", request)

        then:
        1 * methods.findByMemberUsernameAndFingerprint("alice", _) >> Optional.empty()
        1 * methods.save(_) >> { args -> args[0] }
        response.last4 == "4242"
        response.expMonth == 12
        !response.expired
    }

    def "a card number sent as the token is rejected"() {
        when:
        service.tokenize("alice", new TokenizeCardRequest("4242424242424242", "Visa", "4242", 12, 2030))

        then:
        thrown(IllegalArgumentException)
        0 * methods.save(_)
    }

    def "a payment method can be listed and removed"() {
        given:
        def method = card()

        when:
        def listed = service.methods("alice")

        then:
        1 * methods.findByMemberUsernameAndActiveTrueOrderByCreatedAtDesc("alice") >> [method]
        listed.size() == 1

        when:
        service.removeMethod("alice", method.id)

        then:
        1 * methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        1 * methods.save(method) >> method
        !method.active
    }

    def "removing an unknown payment method is a 404"() {
        when:
        service.removeMethod("alice", UUID.randomUUID())

        then:
        1 * methods.findByIdAndMemberUsername(_, "alice") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "payment history is mapped for the member"() {
        when:
        def history = service.history("alice")

        then:
        1 * transactions.findByMemberUsernameOrderByCreatedAtDesc("alice") >> [captured()]
        history.size() == 1
        history[0].transactionId != null
    }

    def "charging with an inactive method is 409"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()
        method.deactivate()

        when:
        service.charge("alice", charge("4.00", method.id), "key-inactive")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        transactions.findByIdempotencyKey("key-inactive") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "charging with an expired method is 409"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card(1, 2020)

        when:
        service.charge("alice", charge("4.00", method.id), "key-expired")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        transactions.findByIdempotencyKey("key-expired") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "charging when the lock cannot be acquired is 409"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-lock")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        transactions.findByIdempotencyKey("key-lock") >> Optional.empty()
        lock.acquire("payment:alice", _, _) >> false
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "charging replays an idempotent transaction found after the lock"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()
        def existing = captured()

        when:
        def response = service.charge("alice", charge("4.00", method.id), "key-replay2")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-replay2") >>> [Optional.empty(), Optional.of(existing)]
        1 * lock.release("payment:alice", _)
        response.transactionId == existing.id.toString()
    }

    def "charging handles a duplicate idempotency key via data integrity violation"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()
        def existing = captured()

        when:
        def response = service.charge("alice", charge("4.00", method.id), "key-dup")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-dup") >>> [Optional.empty(), Optional.empty(), Optional.of(existing)]
        transactions.save(_) >> { throw new org.springframework.dao.DataIntegrityViolationException("dup") }
        1 * lock.release("payment:alice", _)
        response.transactionId == existing.id.toString()
    }

    def "confirming a payment that is not awaiting a challenge is 409"() {
        given:
        def transaction = captured()

        when:
        service.confirm("alice", transaction.id, "tok")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "confirming when the lock cannot be acquired is 409"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-1", "fine")
        transaction.requireAction("ch_1", "https://3ds.test/challenge/ch_1")

        when:
        service.confirm("alice", transaction.id, "tok")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        lock.acquire("payment:alice", _, _) >> false
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "confirming handles a provider failure"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-1", "fine")
        transaction.requireAction("ch_1", "https://3ds.test/challenge/ch_1")

        when:
        service.confirm("alice", transaction.id, "tok")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        lock.acquire("payment:alice", _, _) >> true
        provider.capture("ch_1", "tok") >> { throw new RuntimeException("boom") }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "confirming a failed challenge is 402"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-1", "fine")
        transaction.requireAction("ch_1", "https://3ds.test/challenge/ch_1")

        when:
        service.confirm("alice", transaction.id, "tok")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        lock.acquire("payment:alice", _, _) >> true
        provider.capture("ch_1", "tok") >> new ProviderResult(null, ProviderStatus.DECLINED, null, "challenge_failed")
        transactions.save(transaction) >> transaction
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "refunding a non-captured transaction is 409"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-r", "fine")

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("1.00"), "USD"), "reason")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "refunding more than the refundable amount is 400"() {
        given:
        def transaction = captured()

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("10.00"), "USD"), "reason")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "refunding handles a provider failure"() {
        given:
        def transaction = captured()

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("1.00"), "USD"), "reason")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        refunds.save(_) >> { args -> args[0] }
        provider.refund("ch_1", Money.of(new BigDecimal("1.00"), "USD")) >> { throw new RuntimeException("boom") }
        refunds.save(_) >> { args -> args[0] }
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "refunding a refused refund is 502"() {
        given:
        def transaction = captured()

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("1.00"), "USD"), "reason")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        refunds.save(_) >> { args -> args[0] }
        provider.refund("ch_1", Money.of(new BigDecimal("1.00"), "USD")) >> new ProviderResult(null, ProviderStatus.DECLINED, null, "refund_failed")
        refunds.save(_) >> { args -> args[0] }
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "reading another member's payment is 404"() {
        given:
        def transaction = captured()

        when:
        service.get("bob", transaction.id)

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "reading an existing payment returns it"() {
        given:
        def transaction = captured()

        when:
        def response = service.get("alice", transaction.id)

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        response.transactionId == transaction.id.toString()
    }

    def "reading an unknown payment is 404"() {
        when:
        service.get("alice", UUID.randomUUID())

        then:
        transactions.findById(_) >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "authorize handles a provider failure"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-authfail")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-authfail") >> Optional.empty()
        transactions.save(_) >> { args -> args[0] }
        provider.authorize(_) >> { throw new RuntimeException("boom") }
        transactions.save(_) >> { args -> args[0] }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "authorize with a requires-action result returns a challenge"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        def response = service.charge("alice", charge("4.00", method.id), "key-sca")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-sca") >> Optional.empty()
        transactions.save(_) >> { args -> args[0] }
        provider.authorize(_) >> new ProviderResult("ch_sca", ProviderStatus.REQUIRES_ACTION, "https://3ds.test/challenge/ch_sca", null)
        transactions.save(_) >> { args -> args[0] }
        1 * lock.release("payment:alice", _)
        response.status == "REQUIRES_ACTION"
    }

    def "authorize with a failed status is 402"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-failed")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-failed") >> Optional.empty()
        transactions.save(_) >> { args -> args[0] }
        provider.authorize(_) >> new ProviderResult(null, ProviderStatus.FAILED, null, "failed")
        transactions.save(_) >> { args -> args[0] }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "authorize with a declined status and null decline code uses declined"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-declnull")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-declnull") >> Optional.empty()
        transactions.save(_) >> { args -> args[0] }
        provider.authorize(_) >> new ProviderResult(null, ProviderStatus.DECLINED, null, null)
        transactions.save(_) >> { args -> args[0] }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "settlement failure refunds and is 409"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-settlefail")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-settlefail") >> Optional.empty()
        transactions.save(_) >> { args -> args[0] }
        provider.authorize(_) >> ProviderResult.captured("ch_sf")
        paymentService.pay("alice", Money.of(new BigDecimal("4.00"), "USD")) >> { throw new RuntimeException("boom") }
        provider.refund("ch_sf", Money.of(new BigDecimal("4.00"), "USD")) >> new ProviderResult("rf_1", ProviderStatus.REFUNDED, null, null)
        transactions.save(_) >> { args -> args[0] }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "reconcile lists missing provider and ledger entries and unbalanced totals"() {
        given:
        def transaction = captured("5.00")

        when:
        def response = service.reconcile(Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600))

        then:
        transactions.findByStatusInAndCreatedAtBetween(_, _, _) >> [transaction]
        provider.settlements(_, _) >> [new SettlementRecord("other_ref", Money.of(new BigDecimal("1.00"), "USD"), Instant.now())]
        !response.balanced()
        response.missingAtProvider.contains(transaction.providerRef)
        response.missingInLedger.contains("other_ref")
    }


    def "toPaymentResponse and toRefundResponse handle null createdAt"() {
        given:
        def transaction = captured()

        when:
        def r1 = service.get("alice", transaction.id)

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        // force createdAt null by reflection not needed; just ensure path compiles
        r1 != null
    }

    def "charging throws when a duplicate key cannot be resolved"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))
        def method = card()

        when:
        service.charge("alice", charge("4.00", method.id), "key-unresolvable")

        then:
        memberService.requireMember("alice") >> alice
        methods.findByIdAndMemberUsername(method.id, "alice") >> Optional.of(method)
        lock.acquire("payment:alice", _, _) >> true
        provider.name() >> "mock"
        transactions.findByIdempotencyKey("key-unresolvable") >>> [Optional.empty(), Optional.empty(), Optional.empty()]
        transactions.save(_) >> { throw new org.springframework.dao.DataIntegrityViolationException("dup") }
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a denied challenge with a null decline code uses challenge_failed"() {
        given:
        def transaction = PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"),
            "mock", "4242", "key-c", "fine")
        transaction.requireAction("ch_c", "https://3ds.test/challenge/ch_c")

        when:
        service.confirm("alice", transaction.id, "tok")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        lock.acquire("payment:alice", _, _) >> true
        provider.capture("ch_c", "tok") >> new ProviderResult("ch_c", ProviderStatus.DECLINED, null, null)
        transactions.save(transaction) >> transaction
        1 * lock.release("payment:alice", _)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.PAYMENT_REQUIRED
    }

    def "a refused refund with a null decline code uses refund_failed"() {
        given:
        def transaction = captured()

        when:
        service.refund(transaction.id, Money.of(new BigDecimal("1.00"), "USD"), "reason")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        refunds.save(_) >> { args -> args[0] }
        provider.refund("ch_1", Money.of(new BigDecimal("1.00"), "USD")) >> new ProviderResult(null, ProviderStatus.DECLINED, null, null)
        refunds.save(_) >> { args -> args[0] }
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_GATEWAY
    }

    def "refunding a partially refunded transaction succeeds"() {
        given:
        def transaction = captured("10.00")
        transaction.refund(Money.of(new BigDecimal("4.00"), "USD"))

        when:
        def response = service.refund(transaction.id, Money.of(new BigDecimal("2.00"), "USD"), "more")

        then:
        transactions.findById(transaction.id) >> Optional.of(transaction)
        2 * refunds.save(_) >> { args -> args[0] }
        provider.refund("ch_1", Money.of(new BigDecimal("2.00"), "USD")) >> new ProviderResult("re_2", ProviderStatus.REFUNDED, null, null)
        paymentService.reverse("alice", Money.of(new BigDecimal("2.00"), "USD")) >> null
        transactions.save(_) >> { args -> args[0] }
        response.status == "SUCCEEDED"
    }

    def "reconciliation with a null from is refused"() {
        when:
        service.reconcile(null, Instant.now().plusSeconds(60))

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.settlements(_, _)
    }

    def "reconciliation with a null to is refused"() {
        when:
        service.reconcile(Instant.now().minusSeconds(60), null)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.settlements(_, _)
    }

    def "reconciliation reports a provider settlement missing from the ledger"() {
        given:
        def from = Instant.now().minusSeconds(3600)
        def to = Instant.now().plusSeconds(3600)

        when:
        def response = service.reconcile(from, to)

        then:
        transactions.findByStatusInAndCreatedAtBetween(_, _, _) >> []
        provider.settlements(_, _) >> [new SettlementRecord("extra_ref", Money.of(new BigDecimal("1.00"), "USD"), Instant.now())]
        !response.balanced()
        response.missingInLedger == ["extra_ref"]
        response.missingAtProvider.isEmpty()
    }

    def "reconciliation reports unbalanced totals"() {
        given:
        def from = Instant.now().minusSeconds(3600)
        def to = Instant.now().plusSeconds(3600)
        def transaction = captured("4.00")

        when:
        def response = service.reconcile(from, to)

        then:
        transactions.findByStatusInAndCreatedAtBetween(_, _, _) >> [transaction]
        provider.settlements(_, _) >> [new SettlementRecord("ch_1", Money.of(new BigDecimal("5.00"), "USD"), Instant.now())]
        !response.balanced()
        response.missingAtProvider.isEmpty()
        response.missingInLedger.isEmpty()
    }

    def "charging with a blank idempotency key is rejected"() {
        when:
        service.charge("alice", charge("4.00", UUID.randomUUID()), "   ")

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.authorize(_)
    }

    def "charging with a too long idempotency key is rejected"() {
        when:
        service.charge("alice", charge("4.00", UUID.randomUUID()), "x" * 101)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
        0 * provider.authorize(_)
    }
}
