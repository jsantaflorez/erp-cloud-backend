package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.dto.TrialBalanceLine;
import com.erp.erp_cloud.entity.AccountPeriodBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * C6 paso 2: the summarized part of each opening-balance query. Every method
 * returns exactly the same row shape as its live twin, restricted to the
 * summarized months: (year * 12 + month - 1) < :untilIdx. The live twin
 * covers entryDate >= the first day of that month index, so the two never
 * overlap (see AccountPeriodBalanceService.split()).
 */
@Repository
public interface AccountPeriodBalanceRepository extends JpaRepository<AccountPeriodBalance, Long> {

    /** Twin of ChartOfAccountsRepository.getTrialBalance(companyId, asOfDate). */
    @Query("""
        SELECT new com.erp.erp_cloud.dto.TrialBalanceLine(
            a.code, a.name, COALESCE(SUM(b.debit), 0), COALESCE(SUM(b.credit), 0))
        FROM AccountPeriodBalance b
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.postingAccount = true
        GROUP BY a.code, a.name
        ORDER BY a.code ASC
    """)
    List<TrialBalanceLine> trialBalance(@Param("companyId") Long companyId, @Param("untilIdx") int untilIdx);

    /** Twin of ChartOfAccountsRepository.getOpeningBalances(). */
    @Query("""
        SELECT a.code,
            CASE WHEN a.nature = 'D' THEN COALESCE(SUM(b.debit), 0) - COALESCE(SUM(b.credit), 0)
                 ELSE COALESCE(SUM(b.credit), 0) - COALESCE(SUM(b.debit), 0) END
        FROM AccountPeriodBalance b
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.postingAccount = true
          AND a.closesAtYearEnd = false
        GROUP BY a.code, a.nature
    """)
    List<Object[]> openingBalances(@Param("companyId") Long companyId, @Param("untilIdx") int untilIdx);

    /** Twin of ChartOfAccountsRepository.getOpeningBalancesForAuxiliary(). */
    @Query("""
        SELECT a.code,
            CASE WHEN a.nature = 'D' THEN COALESCE(SUM(b.debit), 0) - COALESCE(SUM(b.credit), 0)
                 ELSE COALESCE(SUM(b.credit), 0) - COALESCE(SUM(b.debit), 0) END
        FROM AccountPeriodBalance b
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.code BETWEEN :startAccount AND :endAccount
          AND a.postingAccount = true
        GROUP BY a.code, a.nature
        ORDER BY a.code ASC
    """)
    List<Object[]> openingBalancesForAuxiliary(@Param("companyId") Long companyId,
                                               @Param("untilIdx") int untilIdx,
                                               @Param("startAccount") String startAccount,
                                               @Param("endAccount") String endAccount);

    /** Twin of JournalEntryRepository.getAccountBalancesAsOfDate(). */
    @Query("""
        SELECT a.code, CAST(a.nature AS string), COALESCE(SUM(b.debit), 0), COALESCE(SUM(b.credit), 0)
        FROM AccountPeriodBalance b
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.postingAccount = true
        GROUP BY a.code, a.nature
        ORDER BY a.code
    """)
    List<Object[]> accountBalances(@Param("companyId") Long companyId, @Param("untilIdx") int untilIdx);

    /** Twin of JournalEntryRepository.getCostCenterOpeningBalances(). */
    @Query("""
        SELECT cc.code, cc.name,
            COALESCE(SUM(CASE WHEN a.nature = 'D' THEN b.debit - b.credit ELSE b.credit - b.debit END), 0)
        FROM AccountPeriodBalance b
        JOIN b.costCenter cc
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.code BETWEEN :startCode AND :endCode
          AND cc.code = COALESCE(:costCenterCode, cc.code)
        GROUP BY cc.code, cc.name
        ORDER BY cc.code ASC
    """)
    List<Object[]> costCenterOpeningBalances(@Param("companyId") Long companyId,
                                             @Param("untilIdx") int untilIdx,
                                             @Param("startCode") String startCode,
                                             @Param("endCode") String endCode,
                                             @Param("costCenterCode") String costCenterCode);

    /** Twin of JournalEntryRepository.getThirdPartyOpeningBalances(). */
    @Query("""
        SELECT tp.id, tp.documentNumber, tp.businessName, tp.firstName, tp.middleName,
            tp.lastName, tp.secondLastName, tp.tradeName,
            COALESCE(SUM(b.debit - b.credit), 0)
        FROM AccountPeriodBalance b
        JOIN b.thirdParty tp
        JOIN b.account a
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.code BETWEEN :startCode AND :endCode
          AND tp.documentNumber = COALESCE(:thirdPartyDocument, tp.documentNumber)
        GROUP BY tp.id, tp.documentNumber, tp.businessName, tp.firstName, tp.middleName, tp.lastName, tp.secondLastName, tp.tradeName
        ORDER BY tp.documentNumber ASC
    """)
    List<Object[]> thirdPartyOpeningBalances(@Param("companyId") Long companyId,
                                             @Param("untilIdx") int untilIdx,
                                             @Param("startCode") String startCode,
                                             @Param("endCode") String endCode,
                                             @Param("thirdPartyDocument") String thirdPartyDocument);

    /** Twin of JournalEntryRepository.getThirdPartyOpeningBalancesForCostCenter(). */
    @Query("""
        SELECT tp.id, tp.documentNumber, tp.businessName, tp.firstName, tp.middleName,
            tp.lastName, tp.secondLastName, tp.tradeName,
            COALESCE(SUM(b.debit - b.credit), 0)
        FROM AccountPeriodBalance b
        JOIN b.thirdParty tp
        JOIN b.account a
        JOIN b.costCenter cc
        WHERE b.companyId = :companyId
          AND (b.year * 12 + b.month - 1) < :untilIdx
          AND a.code BETWEEN :startCode AND :endCode
          AND tp.documentNumber = COALESCE(:thirdPartyDocument, tp.documentNumber)
          AND cc.code = :costCenterCode
        GROUP BY tp.id, tp.documentNumber, tp.businessName, tp.firstName, tp.middleName, tp.lastName, tp.secondLastName, tp.tradeName
        ORDER BY tp.documentNumber ASC
    """)
    List<Object[]> thirdPartyOpeningBalancesForCostCenter(@Param("companyId") Long companyId,
                                                          @Param("untilIdx") int untilIdx,
                                                          @Param("startCode") String startCode,
                                                          @Param("endCode") String endCode,
                                                          @Param("thirdPartyDocument") String thirdPartyDocument,
                                                          @Param("costCenterCode") String costCenterCode);
}
