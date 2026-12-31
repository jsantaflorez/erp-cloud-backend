package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.DianSubmission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DianSubmissionRepository extends JpaRepository<DianSubmission, Long> {

    List<DianSubmission> findByCompanyIdAndDocumentIdOrderByAttemptAsc(Long companyId, Long documentId);

    /** Always filtered by company: a ZipKey of another company is never found. */
    Optional<DianSubmission> findFirstByCompanyIdAndTrackIdOrderByAttemptDesc(Long companyId, String trackId);

    @Query("SELECT COALESCE(MAX(s.attempt), 0) FROM DianSubmission s WHERE s.companyId = :companyId AND s.documentId = :documentId")
    int maxAttempt(@Param("companyId") Long companyId, @Param("documentId") Long documentId);

    /** Documents of the company that were sent with the given operation (e.g. the habilitacion test set). */
    @Query("SELECT DISTINCT s.documentId FROM DianSubmission s WHERE s.companyId = :companyId AND s.operation = :operation")
    List<Long> documentIdsWithOperation(@Param("companyId") Long companyId,
                                        @Param("operation") com.erp.erp_cloud.enums.DianOperation operation);
}
