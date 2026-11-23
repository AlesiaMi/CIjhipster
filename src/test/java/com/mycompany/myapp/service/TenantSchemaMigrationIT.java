package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class TenantSchemaMigrationIT {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6").withReuse(false);

    @Test
    @Timeout(180)
    void createsIndependentSchemasWithBusinessTables() throws Exception {
        DataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // Minimal global user table for cross-schema foreign keys.
        jdbc.execute("CREATE TABLE public.jhi_user (id BIGINT PRIMARY KEY)");

        TenantSchemaCreationService schemaService = new TenantSchemaCreationService(jdbc);

        TenantLiquibaseMigrationService migrationService = new TenantLiquibaseMigrationService(dataSource, new DefaultResourceLoader());

        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        String schemaA = TenantSchemaNames.forTenant(tenantA);
        String schemaB = TenantSchemaNames.forTenant(tenantB);

        schemaService.createSchema(tenantA);
        migrationService.migrate(tenantA);

        schemaService.createSchema(tenantB);
        migrationService.migrate(tenantB);

        for (String schema : new String[] { schemaA, schemaB }) {
            assertThat(tableExists(jdbc, schema, "competitor")).isTrue();
            assertThat(tableExists(jdbc, schema, "data_source")).isTrue();
            assertThat(tableExists(jdbc, schema, "keyword")).isTrue();
            assertThat(tableExists(jdbc, schema, "collection_run")).isTrue();
            assertThat(tableExists(jdbc, schema, "news_item")).isTrue();
            assertThat(tableExists(jdbc, schema, "analysis_result")).isTrue();
            assertThat(tableExists(jdbc, schema, "ci_alert")).isTrue();
            assertThat(tableExists(jdbc, schema, "analyst_profile")).isTrue();
            assertThat(tableExists(jdbc, schema, "rel_analyst_profile__competitors")).isTrue();

            assertThat(tableExists(jdbc, schema, "databasechangelog")).isTrue();

            assertThat(tableExists(jdbc, schema, "databasechangeloglock")).isTrue();

            assertThat(sequenceExists(jdbc, schema)).isTrue();

            // No Faker sample data should be imported.
            assertThat(countCompetitors(jdbc, schema)).isZero();
        }

        // Identical business IDs in different schemas.
        jdbc.update("INSERT INTO \"" + schemaA + "\".competitor (id, competitor_name, is_active) " + "VALUES (1, 'Company A', true)");

        jdbc.update("INSERT INTO \"" + schemaB + "\".competitor (id, competitor_name, is_active) " + "VALUES (1, 'Company B', true)");

        assertThat(countCompetitors(jdbc, schemaA)).isEqualTo(1);
        assertThat(countCompetitors(jdbc, schemaB)).isEqualTo(1);

        // Re-running migrations must preserve existing data.
        migrationService.migrate(tenantA);

        assertThat(countCompetitors(jdbc, schemaA)).isEqualTo(1);
        assertThat(countCompetitors(jdbc, schemaB)).isEqualTo(1);
    }

    private boolean tableExists(JdbcTemplate jdbc, String schema, String table) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " + "WHERE table_schema = ? AND table_name = ?",
            Integer.class,
            schema,
            table
        );

        return count != null && count == 1;
    }

    private boolean sequenceExists(JdbcTemplate jdbc, String schema) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.sequences " +
                "WHERE sequence_schema = ? " +
                "AND sequence_name = 'sequence_generator'",
            Integer.class,
            schema
        );

        return count != null && count == 1;
    }

    private long countCompetitors(JdbcTemplate jdbc, String schema) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM \"" + TenantSchemaNames.validate(schema) + "\".competitor", Long.class);

        return count == null ? 0 : count;
    }
}
