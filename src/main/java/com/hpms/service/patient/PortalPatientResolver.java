package com.hpms.service.patient;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Finds the patient a portal request is about: the one the logged-in account belongs to, after checking that the
 * client did not ask for anyone else. The one rule of the portal, kept in one place so every call applies it alike.
 */
@Component
public class PortalPatientResolver {

    private static final Logger log = LoggerFactory.getLogger(PortalPatientResolver.class);

    private final PatientRepository patientRepository;
    private final AccountAuditRecorder audit;

    public PortalPatientResolver(PatientRepository patientRepository, AccountAuditRecorder audit) {
        this.patientRepository = patientRepository;
        this.audit = audit;
    }

    /**
     * @param portalSection the part of the portal asked for, named in the audit entry of a refusal
     * @throws AppException {@code PAT_014} when the account is not linked to a patient, {@code PAT_013} when another
     *         patient is asked for; a refusal is audited in its own transaction, so it is kept although the request
     *         fails
     */
    public Patient resolve(String userId, String requestedPatientId, String portalSection) {
        Patient own = patientRepository.findByUser_UserId(userId).orElse(null);
        if (own == null) {
            audit.recordRefusal(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, null,
                    AuditJson.object().put("card", portalSection).put("reason", "account_not_linked").build());
            throw new AppException(PatientErrorCode.PATIENT_ACCOUNT_NOT_LINKED);
        }
        String requested = requestedPatientId == null ? null : requestedPatientId.strip();
        if (requested != null && !requested.isEmpty() && !requested.equals(own.getPatientId())) {
            audit.recordRefusal(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL,
                    fitAuditTargetLength(requested),
                    AuditJson.object().put("card", portalSection).put("reason", "other_patient").build());
            log.warn("User ID: {} asked for the health record of another patient", userId);
            throw new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN);
        }
        return own;
    }

    /** An id the client sent is cut to what the audit column holds before it is recorded. */
    public static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }
}
