package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.CodeRedRequest;
import com.hpms.dto.response.encounter.CodeRedResponse;

/**
 * Starting a Code Red visit: a patient in a life-threatening state goes to the head of the emergency queue without
 * anyone asking who they are first.
 */
public interface CodeRedService {

    /**
     * In one transaction creates the temporary patient with a health record and an emergency visit at the head of the
     * emergency queue, and audits it; once committed, tells the screens of the emergency department.
     *
     * @param starter who presses the button: a receptionist, or a nurse of the emergency department
     * @throws com.hpms.exception.AppException {@code ENC_009} for anyone else, {@code ENC_006} when the user starts too
     *         many in a short time, {@code ENC_003} when the emergency department is not available
     */
    CodeRedResponse activate(CodeRedRequest request, QueueViewer starter);
}
