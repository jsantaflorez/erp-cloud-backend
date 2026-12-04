package com.erp.erp_cloud.enums;

/**
 * C1 (2026-12-03, audit F2-01): who created a journal entry.
 * MANUAL = typed in Contabilidad; SYSTEM = created by Contabilidad's own
 * processes (year-end closing, SIEWIN opening, annulment reverse); MODULE =
 * posted by another module (invoicing, treasury...) from one of its
 * documents, identified by source_module / source_document_id /
 * source_event_type / source_version. A MODULE entry is changed only from
 * its module, never edited, annulled or duplicated from Contabilidad.
 */
public enum EntryOrigin {
    MANUAL,
    SYSTEM,
    MODULE
}
