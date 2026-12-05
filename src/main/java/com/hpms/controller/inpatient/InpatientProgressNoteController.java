package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.request.inpatient.RecordProgressNoteRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.InpatientProgressNoteService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The daily course of an inpatient record. Nurses and doctors read the history of the records of their department;
 * only the doctor in charge adds a note, which the service verifies. The answers carry clinical data and are never
 * cached.
 */
@RestController
@RequestMapping("/api/v1/inpatient-records/{inpatientId}/progress-notes")
@PreAuthorize(InpatientConstants.NOTE_READERS)
public class InpatientProgressNoteController {

    private final InpatientProgressNoteService noteService;

    public InpatientProgressNoteController(InpatientProgressNoteService noteService) {
        this.noteService = noteService;
    }

    /**
     * Adds a note to the record. The {@code Idempotency-Key} header is optional in the signature only so that a
     * missing one is answered by the service with the documented error ({@code CLI_011}), like a malformed one. The
     * same request sent again gets the first note back with 200 and {@code Idempotent-Replayed: true}.
     */
    @PostMapping
    @PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
    public ResponseEntity<BaseResponse<ProgressNoteResponse>> recordNote(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String inpatientId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RecordProgressNoteRequest request) {
        Idempotent<ProgressNoteResponse> note =
                noteService.recordNote(inpatientId, request, idempotencyKey, jwt.getSubject());
        return IdempotentResponses.of(note.replayed(), HttpStatus.CREATED).body(note.replayed()
                ? BaseResponse.ok("Diễn biến điều trị đã được ghi nhận trước đó", note.body())
                : BaseResponse.created("Đã ghi nhận diễn biến điều trị", note.body()));
    }

    /** The notes of the record, the newest first. */
    @GetMapping
    public ResponseEntity<BaseResponse<List<ProgressNoteResponse>>> listNotes(
            Caller caller, @PathVariable String inpatientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + InpatientConstants.NOTE_DEFAULT_PAGE_SIZE) int size) {
        Pageable pageable = PageParams.validatedPageable(page, size, InpatientConstants.NOTE_MAX_PAGE_SIZE);

        Page<ProgressNoteResponse> notes = noteService.listNotes(caller, inpatientId, pageable);
        PaginationMeta meta = PaginationMeta.of(notes.getNumber(), notes.getSize(), notes.getTotalElements());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.okPaged("Lịch sử diễn biến điều trị", notes.getContent(), meta));
    }
}
