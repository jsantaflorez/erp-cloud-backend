package com.erp.erp_cloud.service.billing.secrets;

/**
 * FE paso 5.3 B: where the per-company electronic-invoicing secrets live (certificate .p12, its password, software
 * PIN, technical key of each numbering range). The database keeps only the secret NAME (design 5.2).
 *
 * Implementations: Google Secret Manager in the cloud, a local folder for development. Values are raw bytes; the
 * caller wipes them after use. Names are validated by {@link BillingSecretNames} before reaching a store.
 */
public interface BillingSecretStore {

    /** Latest version of the secret. Throws {@link BillingSecretException} if it does not exist or cannot be read. */
    byte[] read(String name);

    /** Stores a new version, creating the secret if it does not exist yet. Older versions stay (rotation). */
    void write(String name, byte[] value);
}
