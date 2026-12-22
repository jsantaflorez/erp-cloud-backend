package com.erp.erp_cloud.enums;

/** FE (V29): what happens when a company passes its plan's monthly limit of accepted documents. Never blocks a document already in transit. */
public enum OveragePolicy { ALLOW_WARN, REQUIRE_UPGRADE }
