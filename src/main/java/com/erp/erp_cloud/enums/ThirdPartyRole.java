package com.erp.erp_cloud.enums;

/** C7 (V23): roles of a third party; several per third party. */
public enum ThirdPartyRole {
    CUSTOMER("Cliente"),
    SUPPLIER("Proveedor"),
    EMPLOYEE("Empleado"),
    PARTNER("Socio/Accionista"),
    OTHER("Otro");

    private final String displayNameEs;

    ThirdPartyRole(String displayNameEs) {
        this.displayNameEs = displayNameEs;
    }

    public String getDisplayNameEs() {
        return displayNameEs;
    }
}
