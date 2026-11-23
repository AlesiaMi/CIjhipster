package com.mycompany.myapp;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.mycompany.myapp.config.McpSqlTrace;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.service.importer.ImportProgressService;
import com.mycompany.myapp.web.rest.McpSqlTraceResource;
import com.mycompany.myapp.web.websocket.ImportProgressWebSocketHandler;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packagesOf = CIjhipsterApp.class, importOptions = DoNotIncludeTests.class)
class TechnicalStructureTest {

    @ArchTest
    static final ArchRule respectsTechnicalArchitectureLayers =
        layeredArchitecture()
            .consideringAllDependencies()

            .layer("Config")
            .definedBy("..config..")
            .layer("Web")
            .definedBy("..web..")
            .optionalLayer("Service")
            .definedBy("..service..")
            .layer("Security")
            .definedBy("..security..")
            .optionalLayer("Persistence")
            .definedBy("..repository..")
            .layer("Domain")
            .definedBy("..domain..")
            .layer("Multitenancy")
            .definedBy("..multitenancy..")

            .whereLayer("Config")
            .mayNotBeAccessedByAnyLayer()
            .whereLayer("Web")
            .mayOnlyBeAccessedByLayers("Config")
            .whereLayer("Service")
            .mayOnlyBeAccessedByLayers("Web", "Config")
            .whereLayer("Security")
            .mayOnlyBeAccessedByLayers("Config", "Service", "Web", "Multitenancy")
            .whereLayer("Persistence")
            .mayOnlyBeAccessedByLayers("Service", "Security", "Web", "Config", "Multitenancy")
            .whereLayer("Domain")
            .mayOnlyBeAccessedByLayers("Persistence", "Service", "Security", "Web", "Config", "Multitenancy")
            .whereLayer("Multitenancy")
            .mayOnlyBeAccessedByLayers("Config", "Web", "Service", "Security", "Persistence")

            // JHipster bootstrap exceptions.
            .ignoreDependency(belongToAnyOf(CIjhipsterApp.class), alwaysTrue())
            .ignoreDependency(
                alwaysTrue(),
                belongToAnyOf(com.mycompany.myapp.config.Constants.class, com.mycompany.myapp.config.ApplicationProperties.class)
            )

            // Existing import progress integration.
            // TODO: Replace the Service -> Web dependency with an interface.
            .ignoreDependency(belongToAnyOf(ImportProgressService.class), belongToAnyOf(ImportProgressWebSocketHandler.class))

            // Existing MCP diagnostics integration.
            // TODO: Move the trace API contract outside the Config layer.
            .ignoreDependency(belongToAnyOf(McpSqlTraceResource.class), belongToAnyOf(McpSqlTrace.class, McpSqlTrace.TraceResult.class))

            // Tenant entity currently uses schema naming utility.
            // TODO: Move this pure naming logic into a domain-safe package.
            .ignoreDependency(belongToAnyOf(Tenant.class), belongToAnyOf(TenantSchemaNames.class));
}
