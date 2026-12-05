package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.Caller;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The patients admitted and waiting for a bed. The queue is not stored anywhere of its own: it is the inpatient
 * records still in the {@code INITIALIZED} state, so it is never lost and never out of step with the records.
 */
public interface InpatientQueueService {

    /**
     * Lists the waiting patients of the departments the caller works in, the ones waiting longest first.
     *
     * @param caller           the signed-in nurse or doctor, whose departments limit what is listed
     * @param onlyDepartmentCode one of the caller's departments to list alone, or {@code null} for all of them
     * @param pageable         which page to read
     * @return the page of the queue; empty when the caller works in no department
     * @throws AppException {@code ENC_005} when {@code onlyDepartmentCode} is not one of the caller's departments
     */
    Page<InpatientQueueItemResponse> listWaitingQueue(Caller caller, String onlyDepartmentCode, Pageable pageable);
}
