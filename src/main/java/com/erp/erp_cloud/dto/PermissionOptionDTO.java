package com.erp.erp_cloud.dto;

/** Perfiles: one entry of the permission catalog (resource / action / module for grouping). */
public record PermissionOptionDTO(String code, String resource, String action, String module) {}
