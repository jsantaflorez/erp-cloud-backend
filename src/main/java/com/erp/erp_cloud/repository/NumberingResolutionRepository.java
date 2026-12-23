package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** FE (V29): numbering resolutions; every query is scoped by company. */
@Repository
public interface NumberingResolutionRepository extends JpaRepository<NumberingResolution, Long> {

    Optional<NumberingResolution> findByIdAndCompanyId(Long id, Long companyId);

    List<NumberingResolution> findByCompanyIdOrderByDocKindAscPrefixAscRangeFromAsc(Long companyId);

    /**
     * The ACTIVE resolution of a company + kind + prefix, locked (SELECT ... FOR
     * UPDATE) so two documents issued at the same time never take the same number.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM NumberingResolution r
            WHERE r.companyId = :companyId AND r.docKind = :kind AND r.prefix = :prefix
              AND r.status = com.erp.erp_cloud.enums.NumberingResolutionStatus.ACTIVE
            """)
    Optional<NumberingResolution> lockActive(@Param("companyId") Long companyId,
                                             @Param("kind") SalesDocumentKind kind,
                                             @Param("prefix") String prefix);

    /**
     * PENDING resolutions of a company + kind, locked, that are valid on the given day: the
     * candidates to take over when the ACTIVE one runs out or expires (oldest first).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM NumberingResolution r
            WHERE r.companyId = :companyId AND r.docKind = :kind
              AND r.status = com.erp.erp_cloud.enums.NumberingResolutionStatus.PENDING
              AND r.validFrom <= :day AND r.validTo >= :day
            ORDER BY r.validFrom ASC, r.rangeFrom ASC
            """)
    List<NumberingResolution> lockPendingValidOn(@Param("companyId") Long companyId,
                                                 @Param("kind") SalesDocumentKind kind,
                                                 @Param("day") java.time.LocalDate day);

    /** PENDING resolutions ready to take over when the ACTIVE one runs out or expires, oldest range first. */
    List<NumberingResolution> findByCompanyIdAndDocKindAndStatusOrderByValidFromAscRangeFromAsc(
            Long companyId, SalesDocumentKind kind, NumberingResolutionStatus status);

    /** Same company + kind + prefix with a range overlapping [from, to] (the service rejects overlaps). */
    @Query("""
            SELECT COUNT(r) > 0 FROM NumberingResolution r
            WHERE r.companyId = :companyId AND r.docKind = :kind AND r.prefix = :prefix
              AND r.rangeFrom <= :to AND r.rangeTo >= :from
              AND (:excludeId IS NULL OR r.id <> :excludeId)
            """)
    boolean existsOverlap(@Param("companyId") Long companyId, @Param("kind") SalesDocumentKind kind,
                          @Param("prefix") String prefix, @Param("from") Long from, @Param("to") Long to,
                          @Param("excludeId") Long excludeId);
}
