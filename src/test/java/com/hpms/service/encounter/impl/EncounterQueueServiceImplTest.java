package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterQueueRow;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterQueueServiceImplTest {

    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private AccountAuditRecorder audit;

    private EncounterQueueServiceImpl service;

    @BeforeEach
    void setUp() {
        // 20:30 UTC on 16 November is already 17 November in the hospital's time zone
        service = new EncounterQueueServiceImpl(encounterRepository, audit,
                Clock.fixed(Instant.parse("2026-11-16T20:30:00Z"), ZoneOffset.UTC));
        EncounterQueueRow row = new EncounterQueueRow("PK-26-0001", "BN-26-0001", "Nguyễn Văn An",
                LocalDate.of(1985, 8, 15), "MALE", "Sốt cao", "NON_EMERGENCY", 2, 1, "DEP_OUTPATIENT",
                "Khoa Khám ngoại trú", "WAITING", Instant.parse("2026-11-16T20:00:00Z"), LocalDate.of(2026, 11, 17),
                false, false);
        when(encounterRepository.findQueue(any(), anyString(), any()))
                .thenReturn(new PageImpl<>(List.of(row), PAGE, 1));
    }

    @SuppressWarnings("unchecked")
    private Collection<String> departmentsQueried() {
        ArgumentCaptor<Collection<String>> departments = ArgumentCaptor.forClass(Collection.class);
        verify(encounterRepository).findQueue(departments.capture(), eq("WAITING"), eq(PAGE));
        return departments.getValue();
    }

    @Test
    @DisplayName("A receptionist sees both queues: every waiting visit, whatever day it was received")
    void receptionistSeesBothQueues() {
        Page<QueueItemResponse> page = service.list(new QueueViewer("usr_r", "RECEPTIONIST", Set.of()), null, PAGE);

        assertThat(departmentsQueried()).containsExactlyInAnyOrder("DEP_EMERGENCY", "DEP_OUTPATIENT");
        assertThat(page.getContent()).singleElement().satisfies(item -> {
            assertThat(item.encounterId()).isEqualTo("PK-26-0001");
            assertThat(item.queueNumber()).isEqualTo(1);
            assertThat(item.patientName()).isEqualTo("Nguyễn Văn An");
            assertThat(item.patientAge()).isEqualTo(41);
            assertThat(item.priorityLevel()).isEqualTo(2);
            assertThat(item.queueDate()).isEqualTo(LocalDate.of(2026, 11, 17));
            assertThat(item.status()).isEqualTo("WAITING");
        });
        verify(audit).record(eq("usr_r"), eq("VIEW"), eq("clinical_encounter.queue"), eq(null), anyString());
    }

    @Test
    @DisplayName("The queue shows the age, counted on the hospital's day, and never the date of birth")
    void showsTheAgeNotTheBirthDate() {
        EncounterQueueRow birthdayToday = row("PK-1", LocalDate.of(1985, 11, 17));
        EncounterQueueRow birthdayTomorrow = row("PK-2", LocalDate.of(1985, 11, 18));
        when(encounterRepository.findQueue(any(), anyString(), any()))
                .thenReturn(new PageImpl<>(List.of(birthdayToday, birthdayTomorrow), PAGE, 2));

        Page<QueueItemResponse> page = service.list(new QueueViewer("usr_r", "RECEPTIONIST", Set.of()), null, PAGE);

        // the hospital's day is 17 November 2026
        assertThat(page.getContent()).extracting(QueueItemResponse::patientAge).containsExactly(41, 40);
        assertThat(QueueItemResponse.class.getRecordComponents()).extracting(c -> c.getName())
                .doesNotContain("patientDateOfBirth", "citizenId", "phoneNumber", "address");
    }

    @Test
    @DisplayName("The age and gender of a temporary patient are not shown, because the stored values are placeholders")
    void hidesThePlaceholdersOfATemporaryPatient() {
        EncounterQueueRow codeRed = new EncounterQueueRow("PK-26-0103", "BN-26-0450", "CODE RED - 0450",
                LocalDate.of(1900, 1, 1), "OTHER", "Ngưng tim", "EMERGENCY", 1, 3, "DEP_EMERGENCY", "Khoa Cấp cứu",
                "WAITING", Instant.parse("2026-11-16T20:00:00Z"), LocalDate.of(2026, 11, 17), true, true);
        when(encounterRepository.findQueue(any(), anyString(), any()))
                .thenReturn(new PageImpl<>(List.of(codeRed), PAGE, 1));

        Page<QueueItemResponse> page = service.list(new QueueViewer("usr_r", "RECEPTIONIST", Set.of()), null, PAGE);

        assertThat(page.getContent()).singleElement().satisfies(item -> {
            assertThat(item.codeRed()).isTrue();
            assertThat(item.patientName()).isEqualTo("CODE RED - 0450");
            assertThat(item.patientAge()).isNull();
            assertThat(item.patientGender()).isNull();
        });
    }

    private static EncounterQueueRow row(String encounterId, LocalDate dateOfBirth) {
        return new EncounterQueueRow(encounterId, "BN-26-0001", "Nguyễn Văn An", dateOfBirth, "MALE", "Sốt cao",
                "NON_EMERGENCY", 2, 1, "DEP_OUTPATIENT", "Khoa Khám ngoại trú", "WAITING",
                Instant.parse("2026-11-16T20:00:00Z"), LocalDate.of(2026, 11, 17), false, false);
    }

    @Test
    @DisplayName("A nurse of the emergency department only sees the emergency queue")
    void nurseSeesTheirOwnQueue() {
        service.list(new QueueViewer("usr_n", "NURSE", Set.of("DEP_EMERGENCY", "DEP_LABORATORY")), null, PAGE);

        assertThat(departmentsQueried()).containsExactly("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("A doctor of the outpatient department only sees the outpatient queue")
    void doctorSeesTheirOwnQueue() {
        service.list(new QueueViewer("usr_d", "DOCTOR", Set.of("DEP_OUTPATIENT")), "DEP_OUTPATIENT", PAGE);

        assertThat(departmentsQueried()).containsExactly("DEP_OUTPATIENT");
    }

    @Test
    @DisplayName("A nurse asking for another department's queue is refused with ENC_005 and the refusal is audited")
    void nurseCannotReadAnotherQueue() {
        QueueViewer nurse = new QueueViewer("usr_n", "NURSE", Set.of("DEP_EMERGENCY"));

        assertThatThrownBy(() -> service.list(nurse, "DEP_OUTPATIENT", PAGE))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));

        verify(encounterRepository, never()).findQueue(any(), anyString(), any());
        verify(audit).recordRefusal(eq("usr_n"), eq("VIEW"), eq("clinical_encounter.queue"), eq(null), anyString());
    }

    @Test
    @DisplayName("A nurse with no reception department sees an empty queue without a query")
    void nurseWithoutAReceptionDepartment() {
        Page<QueueItemResponse> page = service.list(new QueueViewer("usr_n", "NURSE", Set.of("DEP_INPATIENT")), null,
                PAGE);

        assertThat(page.getContent()).isEmpty();
        verify(encounterRepository, never()).findQueue(any(), anyString(), any());
    }

    @Test
    @DisplayName("Every other role is refused, so the service is safe even without its controller's check")
    void otherRolesAreRefused() {
        for (String role : List.of("ADMIN", "PATIENT", "PARACLINICAL_TECHNICIAN")) {
            assertThatThrownBy(() -> service.list(new QueueViewer("usr_x", role, Set.of("DEP_EMERGENCY")), null, PAGE))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));
        }
        verify(encounterRepository, never()).findQueue(any(), anyString(), any());
    }
}
