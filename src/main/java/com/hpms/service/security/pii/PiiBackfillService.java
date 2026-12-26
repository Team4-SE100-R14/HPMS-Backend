package com.hpms.service.security.pii;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.util.VietnameseText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Brings rows written before PII protection existed (seed data, the receptionist migration) up to the
 * current format: plaintext becomes ciphertext and the blind-index columns are filled. It also fills the
 * accent-free name column used by patient lookup ({@code full_name_search}) and encrypts the address columns.
 *
 * <p>Idempotent: a value that already decrypts keeps its ciphertext, so running it again changes
 * nothing. A stored value that does not decrypt is taken to be plaintext, which is safe because real
 * ciphertext is always far longer than any identifier.
 *
 * <p>Addresses are encrypted with plain SQL rather than through the entities: the entity converter hands back the
 * plaintext either way, so a row that merely needs encrypting looks unchanged to the persistence layer.
 */
@Service
public class PiiBackfillService {

    private static final Logger log = LoggerFactory.getLogger(PiiBackfillService.class);
    private static final int PAGE_SIZE = 100;

    /** Number of rows that were changed, per table; addresses are counted over both tables. */
    public record Result(int patientsUpdated, int staffUpdated, int addressesUpdated) {
    }

    private record Resolved(String ciphertext, String hash) {
    }

    /** Outcome of one page: rows changed, and whether another page follows. */
    private record PageOutcome(int updated, boolean hasNext) {
    }

    private final PatientRepository patientRepository;
    private final MedicalStaffRepository staffRepository;
    private final PiiProtector protector;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public PiiBackfillService(PatientRepository patientRepository,
                              MedicalStaffRepository staffRepository,
                              PiiProtector protector,
                              JdbcTemplate jdbc,
                              PlatformTransactionManager transactionManager) {
        this.patientRepository = patientRepository;
        this.staffRepository = staffRepository;
        this.protector = protector;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public Result run() {
        int patients = 0;
        int staff = 0;
        PageOutcome outcome;
        for (int page = 0; ; page++) {
            int pageNumber = page;
            try {
                outcome = transaction.execute(status -> backfillPatients(pageNumber));
            } catch (RuntimeException batchFailure) {
                log.warn("Batch PII backfill failed on patient page {}; retrying row-by-row: {}",
                        pageNumber, batchFailure.getClass().getSimpleName());
                outcome = backfillPatientsRowByRow(pageNumber);
            }
            patients += outcome.updated();
            if (!outcome.hasNext()) {
                break;
            }
        }
        for (int page = 0; ; page++) {
            int pageNumber = page;
            try {
                outcome = transaction.execute(status -> backfillStaff(pageNumber));
            } catch (RuntimeException batchFailure) {
                log.warn("Batch PII backfill failed on staff page {}; retrying row-by-row: {}",
                        pageNumber, batchFailure.getClass().getSimpleName());
                outcome = backfillStaffRowByRow(pageNumber);
            }
            staff += outcome.updated();
            if (!outcome.hasNext()) {
                break;
            }
        }
        int addresses = encryptAddresses("patient", "patient_id") + encryptAddresses("medical_staff", "staff_id");
        log.info("PII backfill finished: {} patient row(s), {} staff row(s) and {} address(es) updated",
                patients, staff, addresses);
        return new Result(patients, staff, addresses);
    }

    private PageOutcome backfillPatients(int pageNumber) {
        Page<Patient> page = patientRepository.findAll(PageRequest.of(pageNumber, PAGE_SIZE, Sort.by("patientId")));
        List<Patient> changed = new ArrayList<>();
        for (Patient p : page.getContent()) {
            boolean dirty = false;
            Resolved citizenId = resolve(PiiField.CITIZEN_ID, p.getCitizenId());
            dirty |= update(p.getCitizenId(), citizenId.ciphertext(), p::setCitizenId);
            dirty |= update(p.getCitizenIdHash(), citizenId.hash(), p::setCitizenIdHash);

            Resolved phone = resolve(PiiField.PHONE_NUMBER, p.getPhoneNumber());
            dirty |= update(p.getPhoneNumber(), phone.ciphertext(), p::setPhoneNumber);
            dirty |= update(p.getPhoneNumberHash(), phone.hash(), p::setPhoneNumberHash);

            Resolved insurance = resolve(PiiField.HEALTH_INSURANCE_NUMBER, p.getHealthInsuranceNumber());
            dirty |= update(p.getHealthInsuranceNumber(), insurance.ciphertext(), p::setHealthInsuranceNumber);
            dirty |= update(p.getHealthInsuranceNumberHash(), insurance.hash(), p::setHealthInsuranceNumberHash);

            Resolved emergency = resolve(PiiField.EMERGENCY_CONTACT_PHONE, p.getEmergencyContactPhone());
            dirty |= update(p.getEmergencyContactPhone(), emergency.ciphertext(), p::setEmergencyContactPhone);
            dirty |= update(p.getFullNameSearch(), VietnameseText.toSearchForm(p.getFullName()),
                    p::setFullNameSearch);

            if (dirty) {
                changed.add(p);
            }
        }
        patientRepository.saveAll(changed);
        return new PageOutcome(changed.size(), page.hasNext());
    }

    private PageOutcome backfillStaff(int pageNumber) {
        Page<MedicalStaff> page = staffRepository.findAll(PageRequest.of(pageNumber, PAGE_SIZE, Sort.by("staffId")));
        List<MedicalStaff> changed = new ArrayList<>();
        for (MedicalStaff s : page.getContent()) {
            boolean dirty = false;
            Resolved citizenId = resolve(PiiField.CITIZEN_ID, s.getCitizenId());
            dirty |= update(s.getCitizenId(), citizenId.ciphertext(), s::setCitizenId);
            dirty |= update(s.getCitizenIdHash(), citizenId.hash(), s::setCitizenIdHash);

            Resolved phone = resolve(PiiField.PHONE_NUMBER, s.getPhoneNumber());
            dirty |= update(s.getPhoneNumber(), phone.ciphertext(), s::setPhoneNumber);
            dirty |= update(s.getPhoneNumberHash(), phone.hash(), s::setPhoneNumberHash);

            if (dirty) {
                changed.add(s);
            }
        }
        staffRepository.saveAll(changed);
        return new PageOutcome(changed.size(), page.hasNext());
    }

    private PageOutcome backfillPatientsRowByRow(int pageNumber) {
        Page<String> ids = transaction.execute(status -> patientRepository
                .findAll(PageRequest.of(pageNumber, PAGE_SIZE, Sort.by("patientId")))
                .map(Patient::getPatientId));
        if (ids == null) {
            return new PageOutcome(0, false);
        }
        int updated = 0;
        for (String patientId : ids.getContent()) {
            try {
                Boolean saved = transaction.execute(status -> patientRepository.findById(patientId)
                        .map(this::applyPatientBackfill)
                        .map(dirty -> {
                            if (dirty != null) {
                                patientRepository.saveAndFlush(dirty);
                                return true;
                            }
                            return false;
                        }).orElse(false));
                if (Boolean.TRUE.equals(saved)) {
                    updated++;
                }
            } catch (RuntimeException rowFailure) {
                log.error("Skipping PII backfill for patient {} due to data constraint error: {}",
                        patientId, rowFailure.getMessage());
            }
        }
        return new PageOutcome(updated, ids.hasNext());
    }

    private Patient applyPatientBackfill(Patient p) {
        boolean dirty = false;
        Resolved citizenId = resolve(PiiField.CITIZEN_ID, p.getCitizenId());
        dirty |= update(p.getCitizenId(), citizenId.ciphertext(), p::setCitizenId);
        dirty |= update(p.getCitizenIdHash(), citizenId.hash(), p::setCitizenIdHash);

        Resolved phone = resolve(PiiField.PHONE_NUMBER, p.getPhoneNumber());
        dirty |= update(p.getPhoneNumber(), phone.ciphertext(), p::setPhoneNumber);
        dirty |= update(p.getPhoneNumberHash(), phone.hash(), p::setPhoneNumberHash);

        Resolved insurance = resolve(PiiField.HEALTH_INSURANCE_NUMBER, p.getHealthInsuranceNumber());
        dirty |= update(p.getHealthInsuranceNumber(), insurance.ciphertext(), p::setHealthInsuranceNumber);
        dirty |= update(p.getHealthInsuranceNumberHash(), insurance.hash(), p::setHealthInsuranceNumberHash);

        Resolved emergency = resolve(PiiField.EMERGENCY_CONTACT_PHONE, p.getEmergencyContactPhone());
        dirty |= update(p.getEmergencyContactPhone(), emergency.ciphertext(), p::setEmergencyContactPhone);
        dirty |= update(p.getFullNameSearch(), VietnameseText.toSearchForm(p.getFullName()), p::setFullNameSearch);
        return dirty ? p : null;
    }

    private PageOutcome backfillStaffRowByRow(int pageNumber) {
        Page<String> ids = transaction.execute(status -> staffRepository
                .findAll(PageRequest.of(pageNumber, PAGE_SIZE, Sort.by("staffId")))
                .map(MedicalStaff::getStaffId));
        if (ids == null) {
            return new PageOutcome(0, false);
        }
        int updated = 0;
        for (String staffId : ids.getContent()) {
            try {
                Boolean saved = transaction.execute(status -> staffRepository.findById(staffId)
                        .map(s -> {
                            boolean dirty = false;
                            Resolved citizenId = resolve(PiiField.CITIZEN_ID, s.getCitizenId());
                            dirty |= update(s.getCitizenId(), citizenId.ciphertext(), s::setCitizenId);
                            dirty |= update(s.getCitizenIdHash(), citizenId.hash(), s::setCitizenIdHash);

                            Resolved phone = resolve(PiiField.PHONE_NUMBER, s.getPhoneNumber());
                            dirty |= update(s.getPhoneNumber(), phone.ciphertext(), s::setPhoneNumber);
                            dirty |= update(s.getPhoneNumberHash(), phone.hash(), s::setPhoneNumberHash);
                            if (dirty) {
                                staffRepository.saveAndFlush(s);
                                return true;
                            }
                            return false;
                        }).orElse(false));
                if (Boolean.TRUE.equals(saved)) {
                    updated++;
                }
            } catch (RuntimeException rowFailure) {
                log.error("Skipping PII backfill for staff {} due to data constraint error: {}",
                        staffId, rowFailure.getMessage());
            }
        }
        return new PageOutcome(updated, ids.hasNext());
    }

    /**
     * Encrypts, in place, every address of the table that is still plaintext. The table and column names are
     * fixed strings of this class, never user input.
     */
    private int encryptAddresses(String table, String idColumn) {
        int updated = 0;
        String after = "";
        while (true) {
            String lastId = after;
            List<String[]> rows = jdbc.query(
                    "SELECT " + idColumn + ", address FROM " + table + " WHERE address IS NOT NULL AND " + idColumn
                            + " > ? ORDER BY " + idColumn + " LIMIT ?",
                    (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, lastId, PAGE_SIZE);
            if (rows.isEmpty()) {
                return updated;
            }
            for (String[] row : rows) {
                if (!isEncrypted(row[1])) {
                    jdbc.update("UPDATE " + table + " SET address = ? WHERE " + idColumn + " = ?",
                            protector.encrypt(row[1]), row[0]);
                    updated++;
                }
                after = row[0];
            }
        }
    }

    private boolean isEncrypted(String stored) {
        try {
            protector.reveal(stored);
            return true;
        } catch (PiiDecryptionException plaintext) {
            return false;
        }
    }

    /** What the stored forms of a value should be, whether it is still plaintext or already protected. */
    private Resolved resolve(PiiField field, String stored) {
        if (stored == null || stored.isBlank()) {
            return new Resolved(stored, null);
        }
        String plaintext;
        String ciphertext;
        try {
            plaintext = protector.reveal(stored);
            ciphertext = stored;
        } catch (PiiDecryptionException e) {
            plaintext = stored;
            ciphertext = protector.protect(field, stored).ciphertext();
        }
        if (field.isMasked() && !PiiMasker.isWellFormed(field, plaintext.strip())) {
            log.warn("A stored {} does not have the expected format and will be shown fully masked", field);
        }
        return new Resolved(ciphertext, protector.protect(field, plaintext).hash());
    }

    private static boolean update(String current, String next, Consumer<String> setter) {
        if (Objects.equals(current, next)) {
            return false;
        }
        setter.accept(next);
        return true;
    }
}
