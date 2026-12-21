package com.mycompany.myapp.repository;

import com.mycompany.myapp.domain.Competitor;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for the Competitor entity.
 */
@SuppressWarnings("unused")
@Repository
public interface CompetitorRepository extends JpaRepository<Competitor, Long>, JpaSpecificationExecutor<Competitor> {
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Competitor c where c.id = :id")
    Optional<Competitor> findForReportSave(@Param("id") Long id);

    Optional<Competitor> findOneByIdAndOwnerId(Long id, Long ownerId);

    boolean existsByIdAndOwnerId(Long id, Long ownerId);

    @Query(
        """
        select competitor
        from Competitor competitor
        left join fetch competitor.owner
        where competitor.id in :ids
        """
    )
    List<Competitor> findAllByIdsWithOwner(@Param("ids") Collection<Long> ids);

    @Query(
        """
        select competitor
        from Competitor competitor
        where competitor.owner.id = :ownerId
        """
    )
    List<Competitor> findAllByOwnerId(@Param("ownerId") Long ownerId);
}
