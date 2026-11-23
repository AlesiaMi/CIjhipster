package com.mycompany.myapp.service;

import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class GlobalTenantStatisticsService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;

    public GlobalTenantStatisticsService(TenantRepository tenantRepository, UserRepository userRepository, JdbcTemplate jdbcTemplate) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    public GlobalStats getStatistics() {
        List<TenantStats> organizations = new ArrayList<>();

        long competitors = 0;
        long sources = 0;
        long rss = 0;
        long news = 0;
        long analysis = 0;
        long runs = 0;

        for (Tenant tenant : tenantRepository.findAll()) {
            if (tenant.getStatus() != TenantStatus.ACTIVE && tenant.getStatus() != TenantStatus.SUSPENDED) {
                continue;
            }

            TenantStats stats = readTenantStats(tenant);
            organizations.add(stats);

            competitors += stats.competitorsCount();
            sources += stats.sourcesCount();
            rss += stats.rssCount();
            news += stats.newsCount();
            analysis += stats.analysisCount();
            runs += stats.collectionRunsCount();
        }

        long users = userRepository
            .findAll()
            .stream()
            .filter(
                user ->
                    !"admin".equalsIgnoreCase(user.getLogin()) &&
                    !"system".equalsIgnoreCase(user.getLogin()) &&
                    !"anonymoususer".equalsIgnoreCase(user.getLogin())
            )
            .count();

        return new GlobalStats(organizations.size(), users, competitors, sources, rss, news, analysis, runs, List.copyOf(organizations));
    }

    private TenantStats readTenantStats(Tenant tenant) {
        String expectedSchema = TenantSchemaNames.forTenant(tenant.getId());

        String schemaName = TenantSchemaNames.validate(tenant.getSchemaName());

        if (!expectedSchema.equals(schemaName)) {
            throw new IllegalStateException("Tenant schema does not match tenant ID: " + tenant.getId());
        }

        String schema = "\"" + schemaName + "\"";

        String sql =
            "SELECT " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".competitor), " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".data_source), " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".data_source WHERE source_type = 'RSS'), " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".news_item), " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".analysis_result), " +
            "(SELECT COUNT(*) FROM " +
            schema +
            ".collection_run)";

        return jdbcTemplate.queryForObject(sql, (rs, rowNum) ->
            new TenantStats(
                tenant.getId(),
                tenant.getName(),
                tenant.getStatus(),
                rs.getLong(1),
                rs.getLong(2),
                rs.getLong(3),
                rs.getLong(4),
                rs.getLong(5),
                rs.getLong(6)
            )
        );
    }

    public record TenantStats(
        UUID tenantId,
        String tenantName,
        TenantStatus status,
        long competitorsCount,
        long sourcesCount,
        long rssCount,
        long newsCount,
        long analysisCount,
        long collectionRunsCount
    ) {}

    public record GlobalStats(
        long organizationsCount,
        long usersCount,
        long competitorsCount,
        long sourcesCount,
        long rssCount,
        long newsCount,
        long analysisCount,
        long collectionRunsCount,
        List<TenantStats> organizations
    ) {}
}
