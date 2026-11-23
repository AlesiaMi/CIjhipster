package com.mycompany.myapp.service;

import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TenantProvisioningService {

    private static final Logger LOG = LoggerFactory.getLogger(TenantProvisioningService.class);

    private final TenantRepository tenantRepository;
    private final TenantSchemaCreationService schemaCreationService;
    private final TenantLiquibaseMigrationService migrationService;
    private final DataSource dataSource;
    private final TransactionTemplate stateTransaction;

    public TenantProvisioningService(
        TenantRepository tenantRepository,
        TenantSchemaCreationService schemaCreationService,
        TenantLiquibaseMigrationService migrationService,
        DataSource dataSource,
        PlatformTransactionManager transactionManager
    ) {
        this.tenantRepository = tenantRepository;
        this.schemaCreationService = schemaCreationService;
        this.migrationService = migrationService;
        this.dataSource = dataSource;

        this.stateTransaction = new TransactionTemplate(transactionManager);
        this.stateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Tenant createTenant(String name) {
        String normalizedName = name == null ? "" : name.trim();

        if (normalizedName.isEmpty() || normalizedName.length() > 150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Organization name must contain 1 to 150 characters");
        }

        Tenant tenant = stateTransaction.execute(status -> tenantRepository.saveAndFlush(new Tenant(normalizedName)));

        return provision(tenant.getId());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Tenant retryTenant(UUID tenantId) {
        if (tenantId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tenant ID is required");
        }

        return provision(tenantId);
    }

    private Tenant provision(UUID tenantId) {
        long lockKey = tenantId.getMostSignificantBits() ^ tenantId.getLeastSignificantBits();

        boolean started = false;

        try (Connection connection = dataSource.getConnection()) {
            if (!acquireLock(connection, lockKey)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization provisioning is already running");
            }

            try {
                stateTransaction.executeWithoutResult(status -> {
                    Tenant tenant = tenantRepository
                        .findById(tenantId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

                    if (tenant.getStatus() != TenantStatus.PROVISIONING && tenant.getStatus() != TenantStatus.FAILED) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization cannot be provisioned in its current state");
                    }

                    tenant.markProvisioning();
                });

                started = true;

                schemaCreationService.createSchema(tenantId);
                migrationService.migrate(tenantId);

                return stateTransaction.execute(status -> {
                    Tenant tenant = tenantRepository.findById(tenantId).orElseThrow();

                    tenant.markActive();
                    return tenant;
                });
            } finally {
                releaseLock(connection, lockKey);
            }
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            if (started) {
                try {
                    stateTransaction.executeWithoutResult(status -> {
                        Tenant tenant = tenantRepository.findById(tenantId).orElseThrow();

                        tenant.markFailed(exception.getMessage());
                    });
                } catch (Exception statusException) {
                    LOG.error("Could not save FAILED status for tenant {}", tenantId, statusException);
                }
            }

            LOG.error("Tenant provisioning failed: {}", tenantId, exception);

            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Organization provisioning failed", exception);
        }
    }

    private boolean acquireLock(Connection connection, long key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
            statement.setLong(1, key);

            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private void releaseLock(Connection connection, long key) {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
            statement.setLong(1, key);
            statement.executeQuery();
        } catch (SQLException exception) {
            LOG.error("Failed to release tenant provisioning lock", exception);
        }
    }
}
