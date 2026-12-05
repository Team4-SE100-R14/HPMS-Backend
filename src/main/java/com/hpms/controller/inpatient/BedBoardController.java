package com.hpms.controller.inpatient;

import com.hpms.constant.InpatientConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.BedBoardService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * The bed board: the beds of the caller's departments with the patient in each and the latest vital signs. Nurses and
 * doctors only; the answer carries patient data and is never cached.
 */
@RestController
@RequestMapping("/api/v1/beds")
@PreAuthorize(InpatientConstants.BED_READERS)
public class BedBoardController {

    /** The statuses the board filters by; a bed waiting for disinfection is part of {@code MAINTENANCE}. */
    private static final Set<BedStatus> FILTERABLE_STATUSES =
            Set.of(BedStatus.AVAILABLE, BedStatus.OCCUPIED, BedStatus.MAINTENANCE);

    private final BedBoardService bedBoardService;

    public BedBoardController(BedBoardService bedBoardService) {
        this.bedBoardService = bedBoardService;
    }

    /** The cards of the board, the ones that need attention first. */
    @GetMapping
    public ResponseEntity<BaseResponse<List<BedCardResponse>>> listBeds(
            Caller caller,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String room,
            @RequestParam(required = false) String status) {
        List<BedCardResponse> cards = bedBoardService.listBeds(caller, blankToNull(department), blankToNull(room),
                parseStatus(status));
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(cards));
    }

    /** The departments of the caller and their rooms, to fill the choices that narrow the board. */
    @GetMapping("/filters")
    public ResponseEntity<BaseResponse<BedFilterResponse>> getFilters(Caller caller) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(bedBoardService.getFilters(caller)));
    }

    /** One bed with the room, the department and the doctor in charge. */
    @GetMapping("/{bedId}")
    public ResponseEntity<BaseResponse<BedDetailResponse>> getBed(Caller caller, @PathVariable String bedId) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(bedBoardService.getBed(caller, bedId)));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** A status the board filters by, or null when none was asked for; anything else is a bad request. */
    private static BedStatus parseStatus(String status) {
        String stripped = blankToNull(status);
        if (stripped == null) {
            return null;
        }
        try {
            BedStatus parsed = BedStatus.valueOf(stripped);
            if (FILTERABLE_STATUSES.contains(parsed)) {
                return parsed;
            }
        } catch (IllegalArgumentException unknownStatus) {
            // falls through to the refusal below
        }
        throw new AppException(SystemErrorCode.INVALID_PARAMETER);
    }
}
