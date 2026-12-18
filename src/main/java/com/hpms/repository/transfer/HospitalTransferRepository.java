package com.hpms.repository.transfer;

import com.hpms.entity.transfer.HospitalTransfer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface HospitalTransferRepository extends JpaRepository<HospitalTransfer, String> {

    /** The visit of the form, read without loading the form, so that the visit can be locked first. */
    @Query("select t.encounterId from HospitalTransfer t where t.transferId = :transferId")
    Optional<String> findEncounterIdById(@Param("transferId") String transferId);

    /** Loads the form and locks its row until the transaction ends; its visit is locked before it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from HospitalTransfer t where t.transferId = :transferId")
    Optional<HospitalTransfer> findByIdForUpdate(@Param("transferId") String transferId);

    /** Whether the visit has a form in this status. */
    boolean existsByEncounterIdAndStatus(String encounterId, String status);

    /** The form of the visit in effect; meant for the issued status, of which a visit has at most one. */
    Optional<HospitalTransfer> findByEncounterIdAndStatus(String encounterId, String status);

    /** The form an earlier request with this key created for the visit. */
    Optional<HospitalTransfer> findByEncounterIdAndIdempotencyKey(String encounterId, String idempotencyKey);

    /** All forms of the visit, the latest first. */
    List<HospitalTransfer> findByEncounterIdOrderBySignedAtDescTransferIdDesc(String encounterId);
}
