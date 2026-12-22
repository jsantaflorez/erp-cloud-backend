package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** FE (V29): light product catalog; every query is scoped by company. */
@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

    Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

    Optional<Product> findByCompanyIdAndCode(Long companyId, String code);

    List<Product> findByCompanyIdAndActiveTrueOrderByCodeAsc(Long companyId);
}
