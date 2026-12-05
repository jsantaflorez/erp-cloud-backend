package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.posting.PostingRequest;
import com.erp.erp_cloud.posting.PostingRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** C3: posting requests (outbox). The relay takes them with PostingQueue (JDBC). */
@Repository
public interface PostingRequestRepository extends JpaRepository<PostingRequest, Long> {

    /** Inbox: one company's requests, newest first, optionally of one status. */
    Page<PostingRequest> findByCompanyIdOrderByIdDesc(Long companyId, Pageable pageable);

    Page<PostingRequest> findByCompanyIdAndStatusOrderByIdDesc(Long companyId, PostingRequestStatus status,
                                                               Pageable pageable);

    Optional<PostingRequest> findByIdAndCompanyId(Long id, Long companyId);

    /** Inbox tabs: rows of [status, count] for one company. */
    @Query("SELECT r.status, COUNT(r) FROM PostingRequest r WHERE r.companyId = :companyId GROUP BY r.status")
    List<Object[]> countByStatus(@Param("companyId") Long companyId);

    Optional<PostingRequest> findByCompanyIdAndSourceModuleAndSourceDocumentIdAndSourceEventTypeAndSourceVersion(
            Long companyId, String sourceModule, String sourceDocumentId, String sourceEventType, Integer sourceVersion);
}
