package com.hpms.controller.encounter;

import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterExaminationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The symptoms and the diagnoses of a visit (UC-EXAM-02). Doctors only; which visit a doctor may read or change is
 * decided by the service: the doctor of the visit. The draft is saved with {@code PATCH} so that the automatic save
 * and the manual one are the same call, and saving the same content again changes nothing.
 */
@RestController
@RequestMapping("/api/v1/encounters")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class EncounterExaminationController {

    private final EncounterExaminationService examinationService;

    public EncounterExaminationController(EncounterExaminationService examinationService) {
        this.examinationService = examinationService;
    }

    /** What has been saved so far, with the patient and the visit: everything the examination screen needs to open. */
    @GetMapping("/{encounterId}/examination")
    public ResponseEntity<BaseResponse<ExaminationResponse>> read(Caller caller, @PathVariable String encounterId) {
        ExaminationResponse examination = examinationService.read(caller, encounterId);
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Thông tin khám của lượt khám", examination));
    }

    /** Saves the fields that are sent and answers with the examination as it is now, and when it was saved. */
    @PatchMapping("/{encounterId}/examination")
    public ResponseEntity<BaseResponse<ExaminationResponse>> save(
            Caller caller, @PathVariable String encounterId, @Valid @RequestBody SaveExaminationRequest request) {
        ExaminationResponse saved = examinationService.save(caller, encounterId, request);
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã lưu thông tin khám", saved));
    }
}
