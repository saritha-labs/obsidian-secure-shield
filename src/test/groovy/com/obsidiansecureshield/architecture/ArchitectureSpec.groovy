package com.obsidiansecureshield.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition
import spock.lang.Specification

/**
 * Architecture rules that keep the layers honest as the code grows. A failing
 * rule is a design error, not a style issue.
 */
class ArchitectureSpec extends Specification {

    private static final JavaClasses CLASSES = new ClassFileImporter()
        .withImportOption(new ImportOption.DoNotIncludeTests())
        .importPackages("com.obsidiansecureshield")

    def "controllers do not touch repositories directly"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..repository..")
            .check(CLASSES)
    }

    def "controllers do not open transactions or use the JPA entity manager"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "org.springframework.transaction..", "jakarta.persistence..")
            .check(CLASSES)
    }

    def "the domain does not depend on services, controllers or repositories"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "..service..", "..controller..", "..repository..")
            .check(CLASSES)
    }

    def "services do not depend on controllers"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAPackage("..controller..")
            .check(CLASSES)
    }

    def "the security package does not depend on services or controllers"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..security..")
            .should().dependOnClassesThat().resideInAnyPackage("..service..", "..controller..")
            .check(CLASSES)
    }

    def "the payment provider contract does not depend on services or controllers"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..payment..")
            .should().dependOnClassesThat().resideInAnyPackage("..service..", "..controller..")
            .check(CLASSES)
    }

    def "configuration classes do not depend on controllers"() {
        expect:
        ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..config..")
            .should().dependOnClassesThat().resideInAPackage("..controller..")
            .check(CLASSES)
    }
}
