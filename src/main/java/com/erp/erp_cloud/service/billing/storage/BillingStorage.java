package com.erp.erp_cloud.service.billing.storage;

/**
 * FE (design 5.2): private storage of electronic-invoicing files (signed XML, DIAN answers, PDF). Files are
 * immutable: {@link #put} never overwrites (a new version of a document gets a new file name). Every call takes the
 * company of the token and checks the path belongs to it ({@link BillingStoragePaths#requireOwned}).
 */
public interface BillingStorage {

    void put(long companyId, String path, byte[] content, String contentType);

    byte[] get(long companyId, String path);
}
