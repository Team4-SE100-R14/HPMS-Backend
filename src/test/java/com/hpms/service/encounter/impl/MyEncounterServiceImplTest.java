package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.MyEncounterResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.MyEncounterRow;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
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

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MyEncounterServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private AccountAuditRecorder audit;

    private MyEncounterServiceImpl service;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        when(accessPolicy.staffIdOf("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        service = new MyEncounterServiceImpl(encounterRepository, accessPolicy, audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static MyEncounterRow row(String id, String status, String patient, String name, LocalDate born,
                                      int number, Instant started) {
        return new MyEncounterRow(id, status, patient, name, born, "MALE", "Sốt cao liên tục 3 ngày", number,
                "DEP_OUTPATIENT", started, null);
    }

    @Test
    @DisplayName("The doctor gets the visits the query found, with the patient and the age counted on the hospital's day")
    void listsTheOpenVisits() {
        when(encounterRepository.findOpenOfDoctor(eq("NV-26-0002"), any())).thenReturn(List.of(
                row("PK-26-0128", "IN_PROGRESS", "BN-26-0001", "Nguyễn Văn An", LocalDate.of(1985, 8, 15), 3,
                        Instant.parse("2026-11-26T02:15:42Z")),
                row("PK-26-0120", "AWAITING_LAB", "BN-26-0002", "Trần Thị Bích", LocalDate.of(1997, 11, 27), 1,
                        Instant.parse("2026-11-26T01:30:00Z"))));

        List<MyEncounterResponse> mine = service.listOpen(caller);

        assertThat(mine).extracting(MyEncounterResponse::encounterId).containsExactly("PK-26-0128", "PK-26-0120");
        MyEncounterResponse first = mine.get(0);
        assertThat(first.status()).isEqualTo("IN_PROGRESS");
        assertThat(first.patient().patientId()).isEqualTo("BN-26-0001");
        assertThat(first.patient().fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(first.patient().age()).isEqualTo(41);
        assertThat(first.patient().gender()).isEqualTo("MALE");
        assertThat(first.chiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
        assertThat(first.queueNumber()).isEqualTo(3);
        assertThat(first.departmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(first.startedAt()).isEqualTo(Instant.parse("2026-11-26T02:15:42Z"));
        // born on 27 November 1997: still 28 on 26 November 2026, the day before the birthday
        assertThat(mine.get(1).patient().age()).isEqualTo(28);
    }

    @Test
    @DisplayName("Only the visits of the signed-in doctor are asked for, in the statuses the access policy allows")
    void asksForTheDoctorsOwnVisitsInTheReadableStatuses() {
        when(encounterRepository.findOpenOfDoctor(anyString(), any())).thenReturn(List.of());

        service.listOpen(caller);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> statuses = ArgumentCaptor.forClass(Collection.class);
        verify(encounterRepository).findOpenOfDoctor(eq("NV-26-0002"), statuses.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder("IN_PROGRESS", "AWAITING_LAB");
        assertThat(statuses.getValue()).containsExactlyInAnyOrderElementsOf(EncounterAccessPolicy.READABLE_STATUSES);
    }

    @Test
    @DisplayName("A doctor with no open visit gets an empty list, never null")
    void nothingOpen() {
        when(encounterRepository.findOpenOfDoctor(anyString(), any())).thenReturn(List.of());

        assertThat(service.listOpen(caller)).isEmpty();
    }

    @Test
    @DisplayName("Every read is recorded with how many visits were read")
    void auditsTheRead() {
        when(encounterRepository.findOpenOfDoctor(anyString(), any())).thenReturn(List.of(
                row("PK-26-0128", "IN_PROGRESS", "BN-26-0001", "Nguyễn Văn An", LocalDate.of(1985, 8, 15), 3, NOW)));

        service.listOpen(caller);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("VIEW"), eq("clinical_encounter.mine"), isNull(), diff.capture());
        assertThat(diff.getValue()).contains("resultCount").contains("1").doesNotContain("Nguyễn");
    }

    @Test
    @DisplayName("An account without a staff profile is refused with ENC_009 and nothing is read")
    void accountWithoutStaffProfile() {
        when(accessPolicy.staffIdOf("usr_doctor")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listOpen(caller))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_009"));

        verify(encounterRepository, never()).findOpenOfDoctor(anyString(), any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), any(), anyString());
    }
}
