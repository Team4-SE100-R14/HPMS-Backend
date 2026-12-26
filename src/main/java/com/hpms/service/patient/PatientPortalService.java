package com.hpms.service.patient;

import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.request.patient.UpdateOwnProfileRequest;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.enums.PiiField;

import java.util.List;

/**
 * What a patient sees and safely manages in their own portal profile. Clinical identity and medical records stay
 * staff-verified; patients may update their contact details and profile avatar.
 */
public interface PatientPortalService {

    PatientProfileResponse profile(String userId, String requestedPatientId);

    OwnUnmaskResponse unmask(String userId, String requestedPatientId, List<PiiField> attributes);

    PatientProfileResponse updateProfile(String userId, String requestedPatientId, UpdateOwnProfileRequest request);

    AvatarUploadInitResponse initAvatarUpload(String userId, String requestedPatientId, AvatarUploadInitRequest request);

    PatientProfileResponse confirmAvatarUpload(String userId, String requestedPatientId, String objectKey);
}
