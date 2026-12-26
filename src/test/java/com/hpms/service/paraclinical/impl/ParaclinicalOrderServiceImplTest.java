package com.hpms.service.paraclinical.impl;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.paraclinical.ParaclinicalOrderAssembler;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Doctor acknowledging completed paraclinical orders: single-active-encounter guard and idempotency. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ParaclinicalOrderServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-20T09:00:00Z");
    private static final String USER_ID = "usr_doc";
    private static final String STAFF_ID = "NV-26-0001";
    private static final String ENCOUNTER_ID = "PK-26-0001";
    private static final String ORDER_ID = "CLS-26-0001";

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private ParaclinicalOrderRepository orderRepository;
    @Mock private ParaclinicalOrderDetailRepository detailRepository;
    @Mock private ParaclinicalServiceRepository serviceRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private ParaclinicalOrderAssembler assembler;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;

    private ParaclinicalOrderServiceImpl service;
    private MedicalStaff doctor;
    private ClinicalEncounter encounter;
    private ParaclinicalOrder order;
    private ParaclinicalOrderResponse response;

    @BeforeEach
    void setUp() {
        service = new ParaclinicalOrderServiceImpl(
                encounterRepository, orderRepository, detailRepository, serviceRepository,
                medicalStaffRepository, accessPolicy, assembler, codeGenerator, audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
        doctor = MedicalStaff.builder().staffId(STAFF_ID).fullName("BS. Nguyễn").build();
        encounter = ClinicalEncounter.builder()
                .encounterId(ENCOUNTER_ID)
                .doctor(doctor)
                .status("AWAITING_LAB")
                .isLocked(false)
                .build();
        order = ParaclinicalOrder.builder()
                .orderId(ORDER_ID)
                .encounter(encounter)
                .overallStatus("COMPLETED")
                .build();
        response = new ParaclinicalOrderResponse(ORDER_ID, ENCOUNTER_ID, "Viêm phổi", "COMPLETED",
                NOW.minusSeconds(600), STAFF_ID, "BS. Nguyễn", NOW, STAFF_ID, List.of());

        when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
        when(accessPolicy.mayHandleParaclinical(STAFF_ID, encounter)).thenReturn(true);
        when(medicalStaffRepository.findByIdForUpdate(STAFF_ID)).thenReturn(Optional.of(doctor));
        when(medicalStaffRepository.getReferenceById(STAFF_ID)).thenReturn(doctor);
        when(encounterRepository.findByIdForUpdate(ENCOUNTER_ID)).thenReturn(Optional.of(encounter));
        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
        when(assembler.assemble(order)).thenReturn(response);
    }

    @Test
    @DisplayName("Acknowledging results while already examining another patient is refused with ENC_008 (CL-02)")
    void refusesWhenDoctorAlreadyExaminingAnotherPatient() {
        when(encounterRepository.isExamining(STAFF_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.acknowledge(ENCOUNTER_ID, ORDER_ID, USER_ID))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo(EncounterErrorCode.DOCTOR_ALREADY_EXAMINING.code()));

        assertThat(encounter.getStatus()).isEqualTo("AWAITING_LAB");
        assertThat(order.getAcknowledgedAt()).isNull();
        verify(audit).recordRefusal(eq(USER_ID), eq("UPDATE"), eq("paraclinical_order"), eq(ORDER_ID),
                contains("DOCTOR_ALREADY_EXAMINING"));
        verify(audit, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Acknowledging results when doctor has no other IN_PROGRESS encounter resumes IN_PROGRESS and locks doctor first")
    void acknowledgesAndResumesWhenDoctorIsFree() {
        when(encounterRepository.isExamining(STAFF_ID)).thenReturn(false);

        Idempotent<ParaclinicalOrderResponse> result = service.acknowledge(ENCOUNTER_ID, ORDER_ID, USER_ID);

        assertThat(result.replayed()).isFalse();
        assertThat(encounter.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(order.getAcknowledgedAt()).isEqualTo(NOW);
        assertThat(order.getAcknowledgedBy()).isSameAs(doctor);

        InOrder lockOrder = inOrder(medicalStaffRepository, encounterRepository, orderRepository);
        lockOrder.verify(medicalStaffRepository).findByIdForUpdate(STAFF_ID);
        lockOrder.verify(encounterRepository).findByIdForUpdate(ENCOUNTER_ID);
        lockOrder.verify(orderRepository).findByIdForUpdate(ORDER_ID);
    }

    @Test
    @DisplayName("Replaying an already-acknowledged order returns replay even if the doctor is examining another patient")
    void replaysAlreadyAcknowledgedOrder() {
        order.setAcknowledgedAt(NOW.minusSeconds(30));
        when(encounterRepository.isExamining(STAFF_ID)).thenReturn(true);

        Idempotent<ParaclinicalOrderResponse> result = service.acknowledge(ENCOUNTER_ID, ORDER_ID, USER_ID);

        assertThat(result.replayed()).isTrue();
        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }
}
