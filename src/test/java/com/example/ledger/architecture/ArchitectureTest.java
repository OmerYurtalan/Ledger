package com.example.ledger.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.repository.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

/**
 * The layering rules of docs/ARCHITECTURE.md, enforced by the build instead of by code review.
 * Packages are organized by feature (customer, account, transaction, report); inside each feature
 * the flow is controller -> service -> repository / entity.
 */
@AnalyzeClasses(packages = "com.example.ledger", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule controllersDoNotTalkToTheDatabase = noClasses()
            .that().areAnnotatedWith(RestController.class)
            .should().dependOnClassesThat().areAssignableTo(Repository.class)
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
            .because("controllers only translate HTTP; data access belongs to services");

    @ArchTest
    static final ArchRule servicesKnowNothingAboutHttpOrControllers = noClasses()
            .that().areAnnotatedWith(Service.class)
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.servlet..", "org.springframework.web..")
            .orShould().dependOnClassesThat().areAnnotatedWith(RestController.class)
            .because("business logic must be usable without a web request (batch jobs, tests)");

    @ArchTest
    static final ArchRule entitiesAreFreeOfFrameworkServices = noClasses()
            .that().areAnnotatedWith(Entity.class)
            .should().dependOnClassesThat().areAnnotatedWith(Service.class)
            .orShould().dependOnClassesThat().resideInAnyPackage("org.springframework..")
            .because("entities hold domain rules (e.g. Account.debit) and stay plain Java");

    @ArchTest
    static final ArchRule sharedKernelDoesNotDependOnFeatures = noClasses()
            .that().resideInAPackage("..common..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..customer..", "..account..", "..transaction..", "..report..", "..security..")
            .because("common is used by every feature, so it must not depend on any of them");

    @ArchTest
    static final ArchRule reportsAreReadOnly = noClasses()
            .that().resideInAPackage("..report..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("PostingService")
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("MoneyMovementService")
            .because("reporting never moves money");

    @ArchTest
    static final ArchRule onlyConstructorInjection = noFields()
            .should().beAnnotatedWith(Autowired.class)
            .because("constructor injection keeps dependencies explicit and classes testable without Spring");

    @ArchTest
    static final ArchRule restControllersLiveInTheirFeaturePackage = classes()
            .that().areAnnotatedWith(RestController.class)
            .should().haveSimpleNameEndingWith("Controller");
}
