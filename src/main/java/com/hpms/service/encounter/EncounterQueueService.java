package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.QueueItemResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Reading the reception queues (UC-ADM-03). A queue is the set of waiting visits of a department for today.
 */
public interface EncounterQueueService {

    /**
     * Waiting visits of today in calling order (priority, then order of arrival), read from the database.
     *
     * <p>A receptionist sees both reception queues. A nurse or a doctor only sees the queues of the departments in
     * their own token. Every read is audited, and a read that cannot be audited returns nothing.
     *
     * @param departmentCode one queue to read, or {@code null} for every queue the viewer may see
     * @throws com.hpms.exception.AppException {@code ENC_005} when the viewer may not see the requested queue
     */
    Page<QueueItemResponse> list(QueueViewer viewer, String departmentCode, Pageable pageable);
}
