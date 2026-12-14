package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role
import com.obsidiansecureshield.entity.BookCopy
import com.obsidiansecureshield.repository.BookCopyRepository
import org.springframework.beans.factory.annotation.Autowired

import static org.hamcrest.Matchers.hasItem
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class LoanFlowIT extends AbstractIT {

    @Autowired
    BookCopyRepository bookCopyRepository

    def "librarian checks out a copy, the borrower lists it, and another member cannot return it"() {
        given:
        createMember("borrower1", Role.MEMBER, BigDecimal.ZERO)
        createMember("borrower2", Role.MEMBER, BigDecimal.ZERO)
        BookCopy copy = availableCopy()
        def body = """{"memberUsername":"borrower1","copyId":"${copy.id}"}"""

        when:
        def checkout = mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json").content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath('$.title').value(copy.title))
            .andExpect(jsonPath('$.returned').value(false))
            .andReturn().response.contentAsString
        def loanId = objectMapper.readTree(checkout).get("id").asText()

        then:
        mockMvc.perform(get("/api/v1/members/me/loans")
                .header("Authorization", bearer("borrower1", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$[*].id', hasItem(loanId)))

        mockMvc.perform(post("/api/v1/loans/$loanId/return")
                .header("Authorization", bearer("borrower2", "MEMBER")))
            .andExpect(status().isForbidden())

        mockMvc.perform(post("/api/v1/loans/$loanId/return")
                .header("Authorization", bearer("borrower1", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.returned').value(true))
    }

    def "a member cannot check out and an unavailable copy is rejected"() {
        given:
        createMember("borrower3", Role.MEMBER, BigDecimal.ZERO)
        createMember("borrower4", Role.MEMBER, BigDecimal.ZERO)
        BookCopy copy = availableCopy()
        def body = """{"memberUsername":"borrower3","copyId":"${copy.id}"}"""

        expect:
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Authorization", bearer("borrower3", "MEMBER"))
                .contentType("application/json").content(body))
            .andExpect(status().isForbidden())

        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json").content(body))
            .andExpect(status().isCreated())

        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json")
                .content("""{"memberUsername":"borrower4","copyId":"${copy.id}"}"""))
            .andExpect(status().isConflict())
    }

    def "staff returns a loan on behalf of the member"() {
        given:
        createMember("borrower5", Role.MEMBER, BigDecimal.ZERO)
        BookCopy copy = availableCopy()

        when:
        def checkout = mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json")
                .content("""{"memberUsername":"borrower5","copyId":"${copy.id}"}"""))
            .andExpect(status().isCreated())
            .andReturn().response.contentAsString
        def loanId = objectMapper.readTree(checkout).get("id").asText()

        then:
        mockMvc.perform(post("/api/v1/loans/$loanId/return")
                .header("Authorization", bearer("librarian", "LIBRARIAN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.returned').value(true))
    }

    private BookCopy availableCopy() {
        return bookCopyRepository.findAll().find { it.available }
    }
}
