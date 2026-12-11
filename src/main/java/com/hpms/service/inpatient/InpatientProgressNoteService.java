package com.hpms.service.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.inpatient.RecordProgressNoteRequest;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.Caller;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The daily course of an inpatient record. Only the doctor in charge adds a note, only while the record is under
 * treatment, and a note is never changed or deleted afterwards. The doctor and nurses of the treating department
 * read the history.
 */
public interface InpatientProgressNoteService {

    /**
     * Adds a note to the record. The request is safe to retry: the same key with the same content is answered with
     * the note the first request added.
     *
     * @param inpatientId    the record to chart on
     * @param request        what the doctor charts
     * @param idempotencyKey the client's key for this request
     * @param actorUserId    the signed-in doctor
     * @return the note, marked as a replay when this request had already been served
     * @throws AppException {@code CLI_011} for a missing or malformed key, {@code INP_006} when the record does not
     *                      exist, {@code INP_008} when the caller is not the doctor in charge, {@code INP_007} when
     *                      the record is not under treatment, {@code INP_009} when the key was used for other content
     */
    Idempotent<ProgressNoteResponse> recordNote(String inpatientId, RecordProgressNoteRequest request,
                                                String idempotencyKey, String actorUserId);

    /**
     * Lists the notes of the record, the newest first.
     *
     * @param caller      the signed-in doctor or nurse
     * @param inpatientId the record to read
     * @param pageable    which page to read
     * @return the page of notes
     * @throws AppException {@code INP_006} when the record does not exist or is not one of the caller's department
     *                      (the two are answered alike, so a record outside the department is not confirmed)
     */
    Page<ProgressNoteResponse> listNotes(Caller caller, String inpatientId, Pageable pageable);
}
