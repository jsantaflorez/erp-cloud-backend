package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.posting.PostingRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** C3: posting requests (outbox). The relay's own queries come in paso 2. */
@Repository
public interface PostingRequestRepository extends JpaRepository<PostingRequest, Long> {

    Optional<PostingRequest> findByCompanyIdAndSourceModuleAndSourceDocumentIdAndSourceEventTypeAndSourceVersion(
            Long companyId, String sourceModule, String sourceDocumentId, String sourceEventType, Integer sourceVersion);
}
