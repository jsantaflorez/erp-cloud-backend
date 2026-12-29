package com.erp.erp_cloud.service.billing.dian;

/**
 * FE: verification digit (DV) of a Colombian NIT, DIAN algorithm (weights 3, 7, 13, 17, 19, 23, 29, 37, 41, 43,
 * 47, 53, 59, 67, 71 from the right; sum mod 11; 0 or 1 stay, otherwise 11 - remainder). The same formula the third
 * parties screen uses. Lets the XML carry the issuer's DV when the company was created without it.
 */
public final class NitVerificationDigit {

    private static final int[] WEIGHTS = {3, 7, 13, 17, 19, 23, 29, 37, 41, 43, 47, 53, 59, 67, 71};

    private NitVerificationDigit() {}

    public static int of(String nit) {
        String digits = nit == null ? "" : nit.replaceAll("\\D", "");
        if (digits.isEmpty() || digits.length() > WEIGHTS.length) {
            throw new IllegalArgumentException("NIT invalido para calcular el digito de verificacion.");
        }
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            sum += (digits.charAt(digits.length() - 1 - i) - '0') * WEIGHTS[i];
        }
        int r = sum % 11;
        return r > 1 ? 11 - r : r;
    }
}
