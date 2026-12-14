package com.obsidiansecureshield.entity

import spock.lang.Specification

import java.time.LocalDate

class EntitySpec extends Specification {

    def "a new copy is available and can be checked out once"() {
        given:
        def copy = new BookCopy("Secure Systems Design")

        expect:
        copy.available
        copy.title == "Secure Systems Design"
        copy.id != null

        when:
        copy.checkOut()

        then:
        !copy.available

        when:
        copy.checkOut()

        then:
        thrown(IllegalStateException)
    }

    def "a returned copy becomes available again"() {
        given:
        def copy = new BookCopy("Threat Modeling")
        copy.checkOut()

        when:
        copy.checkIn()

        then:
        copy.available
    }

    def "a new loan has a 21 day due date and is not returned"() {
        when:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())

        then:
        loan.id != null
        loan.borrowedAt != null
        loan.dueAt == LocalDate.now().plusDays(21)
        !loan.returned
    }

    def "marking a loan returned flips the flag"() {
        given:
        def loan = new Loan(UUID.randomUUID(), UUID.randomUUID())

        when:
        loan.markReturned()

        then:
        loan.returned
    }
}
