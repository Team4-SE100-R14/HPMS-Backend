package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.enums.BedStatus;
import com.hpms.service.encounter.Caller;

import java.util.List;

/** Reads the beds of the departments of the caller, with the patient lying in each and the latest vital signs. */
public interface BedBoardService {

    /**
     * The cards of the board, the ones that need attention first.
     *
     * @param onlyDepartmentCode a department of the caller to narrow the board to, or null for all of theirs
     * @param onlyRoomNumber     a room to narrow the board to, or null for every room
     * @param onlyStatus         a status to narrow the board to, or null for every bed
     */
    List<BedCardResponse> listBeds(Caller caller, String onlyDepartmentCode, String onlyRoomNumber,
                                 BedStatus onlyStatus);

    /** The inpatient departments of the caller with their rooms, to fill the choices that narrow the board. */
    BedFilterResponse getFilters(Caller caller);

    /** One bed; a bed that does not exist and a bed of another department are both answered as not found. */
    BedDetailResponse getBed(Caller caller, String bedId);
}
