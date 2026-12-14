package com.obsidiansecureshield.domain

import spock.lang.Specification

import java.time.LocalDate

class MemberLifecycleSpec extends Specification {

    private static final String HASH = "x" * 60

    private static Member member(String username = "alice", LocalDate dob = LocalDate.of(1990, 1, 1)) {
        Member.register(username, HASH, "Alice Member", dob, "AB1234567", "555-010-1234")
    }

    def "MFA can be staged, enabled and removed"() {
        given:
        def alice = member()

        when:
        alice.stageMfaSecret("SECRET")

        then:
        alice.mfaSecret == "SECRET"
        !alice.mfaEnabled

        when:
        alice.enableMfa("SECRET")

        then:
        alice.mfaEnabled

        when:
        alice.disableMfa()

        then:
        !alice.mfaEnabled
        alice.mfaSecret == null
    }

    def "a blank MFA secret is refused"() {
        given:
        def alice = member()

        when:
        alice.enableMfa(" ")

        then:
        thrown(IllegalArgumentException)
    }

    def "roles are assigned and cannot be null"() {
        given:
        def alice = member()

        when:
        alice.assignRole(null)

        then:
        thrown(NullPointerException)

        when:
        alice.assignRole(Role.ADMIN)

        then:
        alice.role == Role.ADMIN
    }

    def "consent flags can be updated"() {
        given:
        def alice = member()

        when:
        alice.recordConsent(true, true)

        then:
        alice.marketingConsent
        alice.analyticsConsent
    }

    def "a guardian can be changed or registered"() {
        given:
        def alice = member("alice", LocalDate.now().minusYears(12))

        when:
        alice.changeGuardian("Guardian", "(555) 010-9999")

        then:
        alice.guardianName == "Guardian"
        alice.guardianPhone == "+15550109999"
    }

    def "a guardian requires both a name and a phone"() {
        given:
        def alice = member("alice", LocalDate.now().minusYears(12))

        when:
        alice.registerGuardian("Guardian", null)

        then:
        thrown(IllegalArgumentException)
    }

    def "a password hash must look like BCrypt"() {
        given:
        def alice = member()

        when:
        alice.changePasswordHash("short")

        then:
        thrown(IllegalArgumentException)

        when:
        alice.changePasswordHash("y" * 60)

        then:
        alice.passwordHash == "y" * 60
    }

    def "suspension is reversible"() {
        given:
        def alice = member()

        when:
        alice.suspend("fraud")

        then:
        alice.status == MembershipStatus.SUSPENDED
        alice.suspensionReason == "fraud"

        when:
        alice.reinstate()

        then:
        alice.status == MembershipStatus.ACTIVE
        alice.suspensionReason == null
    }

    def "the minor check uses the supplied date"() {
        given:
        def alice = member("alice", LocalDate.of(2010, 6, 1))

        expect:
        alice.isMinor(LocalDate.of(2026, 1, 1))
        !alice.isMinor(LocalDate.of(2030, 1, 1))
    }

    def "borrowing is blocked by too many loans or a high fine"() {
        given:
        def alice = member()
        def limit = Money.of(new BigDecimal("10.00"), "USD")

        expect:
        alice.canBorrow(0, 5, limit)
        !alice.canBorrow(5, 5, limit)

        when:
        alice.chargeFine(Money.of(new BigDecimal("11.00"), "USD"))

        then:
        !alice.canBorrow(0, 5, limit)
    }

    def "a fine must be positive"() {
        given:
        def alice = member()

        when:
        alice.chargeFine(Money.zero("USD"))

        then:
        thrown(IllegalArgumentException)
    }

    def "accessibility notes reject markup"() {
        given:
        def alice = member()

        when:
        alice.setAccessibilityNotes("<b>large print</b>")

        then:
        thrown(IllegalArgumentException)

        when:
        alice.accessibilityNotes = null

        then:
        noExceptionThrown()
    }

    def "a future date of birth is refused"() {
        when:
        Member.register("future", HASH, "Future", LocalDate.now().plusDays(1), "ID", "555-010-1234")

        then:
        thrown(IllegalArgumentException)
    }

    def "registration normalizes the phone and sanitizes text"() {
        when:
        def alice = Member.register("  alice  ", HASH, "  Alice  ",
            LocalDate.of(1990, 1, 1), " AB1234567 ", "(555) 010-1234")

        then:
        alice.username == "alice"
        alice.fullName == "Alice"
        alice.primaryPhone == "+15550101234"
        alice.governmentIdNumber == "AB1234567"
    }

    def "erasure closes the account and clears secrets"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")
        alice.recordConsent(true, true)

        when:
        alice.anonymizeForErasure()

        then:
        alice.deleted
        alice.status == MembershipStatus.CLOSED
        alice.mfaSecret == null
        !alice.mfaEnabled
        !alice.marketingConsent
        !alice.analyticsConsent
        alice.dateOfBirth == null
        alice.accessibilityNotes == null
    }
}
