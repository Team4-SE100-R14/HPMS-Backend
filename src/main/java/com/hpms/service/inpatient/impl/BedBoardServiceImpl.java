package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.BedStatus;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.mapper.BedMapper;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.BedBoardService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class BedBoardServiceImpl implements BedBoardService {

    private static final Logger log = LoggerFactory.getLogger(BedBoardServiceImpl.class);

    private final BedRepository bedRepository;
    private final DepartmentRepository departmentRepository;
    private final PatientRepository patientRepository;
    private final PiiProtector protector;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public BedBoardServiceImpl(BedRepository bedRepository, DepartmentRepository departmentRepository,
                               PatientRepository patientRepository, PiiProtector protector,
                               AccountAuditRecorder audit, Clock clock) {
        this.bedRepository = bedRepository;
        this.departmentRepository = departmentRepository;
        this.patientRepository = patientRepository;
        this.protector = protector;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data. The entry holds the departments and the number of cards, never a patient.
     */
    @Override
    @Transactional
    public List<BedCardResponse> listBeds(Caller caller, String onlyDepartmentCode, String onlyRoomNumber,
                                          BedStatus onlyStatus) {
        Set<String> departmentsToList = departmentsToList(caller, onlyDepartmentCode);
        if (departmentsToList.isEmpty()) {
            return List.of();
        }

        List<BedRow> beds = bedRepository.findBedRows(departmentsToList, InpatientConstants.BED_OCCUPANT_STATUS)
                .stream()
                .filter(bed -> onlyRoomNumber == null || onlyRoomNumber.equals(bed.roomNumber()))
                .toList();
        Map<String, List<BedReadingRow>> readingsByInpatient = BedMapper.groupByInpatient(readingsOf(beds));

        List<BedCardResponse> cards = beds.stream()
                .map(bed -> BedMapper.toCard(bed, readingsByInpatient.getOrDefault(bed.inpatientId(), List.of())))
                .filter(card -> onlyStatus == null || card.bedStatus() == onlyStatus)
                .sorted(Comparator.comparing(BedCardResponse::cardStatus).thenComparing(BedCardResponse::bedId))
                .toList();

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_BED_BOARD, null,
                AuditJson.object()
                        .put("departments", departmentsToList)
                        .put("resultCount", String.valueOf(cards.size()))
                        .build());
        return cards;
    }

    /** Only names of departments and numbers of rooms: nothing about a patient, so nothing is traced. */
    @Override
    @Transactional(readOnly = true)
    public BedFilterResponse getFilters(Caller caller) {
        Set<String> ownDepartments = ownDepartmentsOf(caller);
        if (ownDepartments.isEmpty()) {
            return new BedFilterResponse(List.of());
        }
        List<Department> departments = departmentRepository.findByDepartmentCodeInAndHasBedsTrueOrderByDepartmentName(
                ownDepartments);
        return BedMapper.toFilters(departments, bedRepository.findRooms(ownDepartments));
    }

    @Override
    @Transactional
    public BedDetailResponse getBed(Caller caller, String bedId) {
        BedRow bed = bedRepository.findBedRow(bedId, InpatientConstants.BED_OCCUPANT_STATUS).orElse(null);
        if (bed == null || !ownDepartmentsOf(caller).contains(bed.departmentCode())) {
            // a bed of another department is not told apart from one that does not exist
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_BED_BOARD,
                    InpatientBedSupport.auditTargetOf(bedId),
                    AuditJson.object().put("reason", InpatientErrorCode.BED_NOT_FOUND.code()).build());
            throw new AppException(InpatientErrorCode.BED_NOT_FOUND);
        }

        List<BedReadingRow> readings = bed.inpatientId() == null
                ? List.of() : bedRepository.findLatestReadings(List.of(bed.inpatientId()));
        Patient patient = bed.patientId() == null
                ? null : patientRepository.findById(bed.patientId()).orElse(null);
        String citizenIdMasked = patient == null ? null
                : protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId());
        String phoneNumberMasked = patient == null ? null
                : protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber());
        String healthInsuranceNumber = patient == null ? null : revealInsuranceNumber(patient);
        String emergencyContactName = patient == null ? null : patient.getEmergencyContactName();
        String emergencyContactPhoneMasked = patient == null ? null
                : protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, patient.getEmergencyContactPhone());

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_BED_BOARD, bedId,
                AuditJson.object().put("departmentCode", bed.departmentCode()).build());
        return BedMapper.toDetail(bed, readings, clock.instant(),
                citizenIdMasked, phoneNumberMasked, healthInsuranceNumber,
                emergencyContactName, emergencyContactPhoneMasked);
    }

    private String revealInsuranceNumber(Patient patient) {
        String stored = patient.getHealthInsuranceNumber();
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return protector.reveal(stored);
        } catch (PiiDecryptionException unreadable) {
            log.error("Stored healthInsuranceNumber of patient ID: {} could not be decrypted", patient.getPatientId());
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED, unreadable);
        }
    }

    /** The latest vital signs of the patients in the beds; no query at all when every bed is empty. */
    private List<BedReadingRow> readingsOf(List<BedRow> beds) {
        List<String> occupants = beds.stream().map(BedRow::inpatientId).filter(Objects::nonNull).toList();
        return occupants.isEmpty() ? List.of() : bedRepository.findLatestReadings(occupants);
    }

    /** The departments of the caller, or the one asked for when it is one of them; any other is refused and traced. */
    private Set<String> departmentsToList(Caller caller, String onlyDepartmentCode) {
        Set<String> ownDepartments = ownDepartmentsOf(caller);
        if (onlyDepartmentCode == null) {
            return ownDepartments;
        }
        if (!ownDepartments.contains(onlyDepartmentCode)) {
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_BED_BOARD, null,
                    AuditJson.object().put("departmentCode", onlyDepartmentCode).build());
            throw new AppException(InpatientErrorCode.BED_DEPARTMENT_FORBIDDEN);
        }
        return Set.of(onlyDepartmentCode);
    }

    private static Set<String> ownDepartmentsOf(Caller caller) {
        return caller.departmentCodes() == null ? Set.of() : new LinkedHashSet<>(caller.departmentCodes());
    }
}
