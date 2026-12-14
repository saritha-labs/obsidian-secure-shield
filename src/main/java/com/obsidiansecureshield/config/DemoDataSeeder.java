package com.obsidiansecureshield.config;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.Role;
import com.obsidiansecureshield.entity.BookCopy;
import com.obsidiansecureshield.repository.BookCopyRepository;
import com.obsidiansecureshield.repository.MemberRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Demo data only. Seeding is disabled by setting shield.demo.seed=false.
 */
@Configuration
@ConditionalOnProperty(name = "shield.demo.seed", havingValue = "true")
@Slf4j
public class DemoDataSeeder {

    private static final String DEMO_PASSWORD = "DemoPass!2026";

    @Bean
    CommandLineRunner seedDemoData(MemberRepository memberRepository,
                                   BookCopyRepository bookCopyRepository,
                                   PasswordEncoder passwordEncoder) {
        return args -> {
            if (memberRepository.count() > 0) {
                return;
            }
            Member admin = Member.restoreForDemo("admin", passwordEncoder.encode(DEMO_PASSWORD),
                "Ada Admin", BigDecimal.ZERO);
            admin.assignRole(Role.ADMIN);
            memberRepository.save(admin);

            Member librarian = Member.restoreForDemo("librarian", passwordEncoder.encode(DEMO_PASSWORD),
                "Liam Librarian", BigDecimal.ZERO);
            librarian.assignRole(Role.LIBRARIAN);
            memberRepository.save(librarian);

            Member alice = Member.register("alice", passwordEncoder.encode(DEMO_PASSWORD),
                "Alice Member", LocalDate.of(1994, 5, 12), "AB1234567", "(555) 010-1234");
            alice.chargeFine(com.obsidiansecureshield.domain.Money.of(new BigDecimal("4.00"), "USD"));
            alice.setAccessibilityNotes("Large print requested");
            alice.recordConsent(true, false);
            memberRepository.save(alice);

            Member minor = Member.register("minor", passwordEncoder.encode(DEMO_PASSWORD),
                "Mia Minor", LocalDate.of(2012, 3, 4), "CD7654321", "555-010-3333");
            minor.registerGuardian("Mo Minor", "555-010-4444");
            memberRepository.save(minor);

            Member suspended = Member.register("suspect", passwordEncoder.encode(DEMO_PASSWORD),
                "Sam Suspended", LocalDate.of(1988, 8, 8), "EF0001111", "555-010-7777");
            suspended.suspend("Fraud investigation");
            memberRepository.save(suspended);

            bookCopyRepository.save(new BookCopy("Secure Systems Design"));
            bookCopyRepository.save(new BookCopy("Threat Modeling"));
            bookCopyRepository.save(new BookCopy("Spring Security in Action"));

            L.info("Demo users seeded (password '{}' for all): admin, librarian, alice, minor, suspect",
                DEMO_PASSWORD);
        };
    }
}
