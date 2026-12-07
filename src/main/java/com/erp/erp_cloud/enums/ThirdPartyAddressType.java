package com.erp.erp_cloud.enums;

/** C7 (V23): one address per type and third party; MAIN mirrors third_parties.address / city_id. */
public enum ThirdPartyAddressType {
    MAIN("Principal"),
    BILLING("Facturación"),
    SHIPPING("Entrega");

    private final String displayNameEs;

    ThirdPartyAddressType(String displayNameEs) {
        this.displayNameEs = displayNameEs;
    }

    public String getDisplayNameEs() {
        return displayNameEs;
    }
}
