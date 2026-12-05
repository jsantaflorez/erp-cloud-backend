package com.erp.erp_cloud.posting;

import java.util.List;
import java.util.Map;

/** C3: a page of the inbox plus how many requests each status has (tabs). */
public record PostingInboxPageDTO(List<PostingInboxItemDTO> items, long total, int page, int size,
                                  Map<String, Long> counts) {
}
