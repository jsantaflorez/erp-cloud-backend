package com.erp.erp_cloud.service.billing.secrets;

import java.util.regex.Pattern;

/**
 * FE paso 5.3 B: secret names per company (design 5.2). Every name starts with "fe-&lt;company_id&gt;-", so a secret is
 * read only for the company of the token (TenantContext), never for an id that came from the client:
 * {@link #requireOwned} is checked before every read.
 *
 * fe-&lt;company&gt;-cert-&lt;certificate&gt;      the .p12/.pfx file
 * fe-&lt;company&gt;-cert-&lt;certificate&gt;-pw   its password (UTF-8)
 * fe-&lt;company&gt;-pin                     software PIN
 * fe-&lt;company&gt;-tk-&lt;resolution&gt;        technical key of a numbering resolution
 */
public final class BillingSecretNames {

    /** Secret Manager ids: letters, digits, '-' and '_', up to 255. */
    private static final Pattern VALID = Pattern.compile("fe-[0-9]+-[a-z0-9-]{1,200}");

    private BillingSecretNames() {}

    public static String certificate(long companyId, long certificateId) {
        return "fe-" + companyId + "-cert-" + certificateId;
    }

    public static String certificatePassword(String certificateSecret) {
        return certificateSecret + "-pw";
    }

    public static String softwarePin(long companyId) {
        return "fe-" + companyId + "-pin";
    }

    public static String technicalKey(long companyId, long resolutionId) {
        return "fe-" + companyId + "-tk-" + resolutionId;
    }

    public static void requireValid(String name) {
        if (name == null || !VALID.matcher(name).matches()) {
            throw new BillingSecretException("Nombre de secreto invalido.", false, null);
        }
    }

    /** The secret must belong to the given company (prefix "fe-&lt;companyId&gt;-"). */
    public static void requireOwned(long companyId, String name) {
        requireValid(name);
        if (!name.startsWith("fe-" + companyId + "-")) {
            throw new BillingSecretException("El secreto no pertenece a la empresa actual.", false, null);
        }
    }
}
