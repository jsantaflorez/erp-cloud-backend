package com.erp.erp_cloud.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C7: one entry of the fiscal responsibility catalog (RUT casilla 53 in Colombia). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FiscalResponsibilityDTO {
    private Long id;
    private String code;
    private String name;
}
