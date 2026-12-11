package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.InpatientProgressNote;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InpatientProgressNoteRepository extends JpaRepository<InpatientProgressNote, String> {

    /** The note an earlier request with this key added to the record, if any. */
    @Query("select n from InpatientProgressNote n join fetch n.doctor "
            + "where n.inpatientRecord.inpatientId = :inpatientId and n.idempotencyKey = :idempotencyKey")
    Optional<InpatientProgressNote> findByInpatientAndIdempotencyKey(@Param("inpatientId") String inpatientId,
                                                                     @Param("idempotencyKey") String idempotencyKey);

    /** The notes of the record with the doctor who wrote each, the newest first. */
    @Query(value = "select n from InpatientProgressNote n join fetch n.doctor "
            + "where n.inpatientRecord.inpatientId = :inpatientId order by n.noteDateTime desc, n.noteId desc",
            countQuery = "select count(n) from InpatientProgressNote n "
                    + "where n.inpatientRecord.inpatientId = :inpatientId")
    Page<InpatientProgressNote> findHistory(@Param("inpatientId") String inpatientId, Pageable pageable);
}
