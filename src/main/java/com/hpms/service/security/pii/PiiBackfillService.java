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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Brings rows written before PII protection existed (seed data, the receptionist migration) up to the
 * current format: plaintext becomes ciphertext, and the blind-index and masked columns are filled. It also fills
 * the accent-free name column used by patient lookup ({@code full_name_search}).
 *
 * <p>Idempotent: a value that already decrypts keeps its ciphertext, so running it again changes
 * nothing. A stored value that does not decrypt is taken to be plaintext, which is safe because real
 * ciphertext is always far longer than any identifier.
 */
@Service
public class PiiBackfillService {

    private static final Logger log = LoggerFactory.getLogger(PiiBackfillService.class);
    private static final int PAGE_SIZE = 100;

    /** Number of rows that were changed. */
    public record Result(int patientsUpdated, int staffUpdated) {
    }

    private record Resolved(String ciphertext, String hash, String masked) {
    }

    /** Outcome of one page: rows changed, and whether another page follows. */
    private record PageOutcome(int updated, boolean hasNext) {
    }

    private final PatientRepository patientRepository;
    private final MedicalStaffRepository staffRepository;
    private final PiiProtector protector;
    private final TransactionTemplate transaction;

    public PiiBackfillService(PatientRepository patientRepository,
                              MedicalStaffRepository staffRepository,
                              PiiProtector protector,
                              PlatformTransactionManager transactionManager) {
        this.patientRepository = patientRepository;
        this.staffRepository = staffRepository;
        this.protector = protector;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public Result run() {
        int patients = 0;
        int staff = 0;
        PageOutcome outcome;
        for (int page = 0; ; page++) {
            int pageNumber = page;
            outcome = transaction.execute(status -> backfillPatients(pageNumber));
            patients += outcome.updated();
            if (!outcome.hasNext()) {
                break;
            }
        }
        for (int page = 0; ; page++) {
            int pageNumber = page;
            outcome = transaction.execute(status -> backfillStaff(pageNumber));
            staff += outcome.updated();
            if (!outcome.hasNext()) {
                break;
            }
        }
        log.info("PII backfill finished: {} patient row(s) and {} staff row(s) updated", patients, staff);
        return new Result(patients, staff);
    }

    private PageOutcome backfillPatients(int pageNumber) {
        Page<Patient> page = patientRepository.findAll(PageRequest.of(pageNumber, PAGE_SIZE, Sort.by("patientId")));
        List<Patient> changed = new ArrayList<>();
        for (Patient p : page.getContent()) {
            boolean dirty = false;
            Resolved citizenId = resolve(PiiField.CITIZEN_ID, p.getCitizenId());
            dirty |= update(p.getCitizenId(), citizenId.ciphertext(), p::setCitizenId);
            dirty |= update(p.getCitizenIdHash(), citizenId.hash(), p::setCitizenIdHash);
            dirty |= update(p.getCitizenIdMasked(), citizenId.masked(), p::setCitizenIdMasked);

            Resolved phone = resolve(PiiField.PHONE_NUMBER, p.getPhoneNumber());
            dirty |= update(p.getPhoneNumber(), phone.ciphertext(), p::setPhoneNumber);
            dirty |= update(p.getPhoneNumberHash(), phone.hash(), p::setPhoneNumberHash);
            dirty |= update(p.getPhoneNumberMasked(), phone.masked(), p::setPhoneNumberMasked);

            Resolved insurance = resolve(PiiField.HEALTH_INSURANCE_NUMBER, p.getHealthInsuranceNumber());
            dirty |= update(p.getHealthInsuranceNumber(), insurance.ciphertext(), p::setHealthInsuranceNumber);
            dirty |= update(p.getHealthInsuranceNumberHash(), insurance.hash(), p::setHealthInsuranceNumberHash);

            Resolved emergency = resolve(PiiField.EMERGENCY_CONTACT_PHONE, p.getEmergencyContactPhone());
            dirty |= update(p.getEmergencyContactPhone(), emergency.ciphertext(), p::setEmergencyContactPhone);
            dirty |= update(p.getEmergencyContactPhoneMasked(), emergency.masked(), p::setEmergencyContactPhoneMasked);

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
            dirty |= update(s.getCitizenIdMasked(), citizenId.masked(), s::setCitizenIdMasked);

            Resolved phone = resolve(PiiField.PHONE_NUMBER, s.getPhoneNumber());
            dirty |= update(s.getPhoneNumber(), phone.ciphertext(), s::setPhoneNumber);
            dirty |= update(s.getPhoneNumberHash(), phone.hash(), s::setPhoneNumberHash);
            dirty |= update(s.getPhoneNumberMasked(), phone.masked(), s::setPhoneNumberMasked);

            if (dirty) {
                changed.add(s);
            }
        }
        staffRepository.saveAll(changed);
        return new PageOutcome(changed.size(), page.hasNext());
    }

    /** What the three stored forms of a value should be, whether it is still plaintext or already protected. */
    private Resolved resolve(PiiField field, String stored) {
        if (stored == null || stored.isBlank()) {
            return new Resolved(stored, null, null);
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
        ProtectedPii protectedValue = protector.protect(field, plaintext);
        return new Resolved(ciphertext, protectedValue.hash(), protectedValue.masked());
    }

    private static boolean update(String current, String next, Consumer<String> setter) {
        if (Objects.equals(current, next)) {
            return false;
        }
        setter.accept(next);
        return true;
    }
}
