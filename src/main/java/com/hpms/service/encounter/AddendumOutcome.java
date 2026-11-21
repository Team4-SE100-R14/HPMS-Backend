package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.AddendumResponse;

/**
 * What adding an addendum led to: the addendum, and whether it was already there because the same request had been
 * sent before (a retry), in which case nothing was created.
 */
public record AddendumOutcome(AddendumResponse addendum, boolean replayed) {
}
