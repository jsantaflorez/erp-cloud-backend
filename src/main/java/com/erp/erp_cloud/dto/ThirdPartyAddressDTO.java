package com.erp.erp_cloud.dto;

import com.erp.erp_cloud.enums.ThirdPartyAddressType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C7: one address of a third party (request: type, address, cityId; response adds cityName). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ThirdPartyAddressDTO {
    private ThirdPartyAddressType type;
    private String address;
    private Long cityId;
    private String cityName;
}
