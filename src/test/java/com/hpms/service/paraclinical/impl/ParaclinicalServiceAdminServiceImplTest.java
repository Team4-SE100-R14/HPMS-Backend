package com.hpms.service.paraclinical.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.paraclinical.CreateParaclinicalServiceRequest;
import com.hpms.dto.request.paraclinical.UpdateParaclinicalServiceRequest;
import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.paraclinical.ParaclinicalServiceAdminService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParaclinicalServiceAdminServiceImplTest {

    @Mock private ParaclinicalServiceRepository serviceRepository;
    @Mock private AccountAuditRecorder audit;

    private ParaclinicalServiceAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ParaclinicalServiceAdminServiceImpl(serviceRepository, audit);
    }

    @Test
    @DisplayName("Lists both active and inactive CLS services with type and query filtering")
    void listsServicesWithFilters() {
        ParaclinicalService cbc = ParaclinicalService.builder()
                .serviceCode("XN-CBC")
                .serviceName("Công thức máu toàn phần")
                .serviceType("LABORATORY")
                .description("Đếm tế bào máu")
                .requiresMediaAttachment(false)
                .isActive(true)
                .build();
        ParaclinicalService mri = ParaclinicalService.builder()
                .serviceCode("CDHA-MRI-NAO")
                .serviceName("Chụp MRI sọ não")
                .serviceType("IMAGING")
                .description("Cộng hưởng từ")
                .requiresMediaAttachment(true)
                .isActive(false)
                .build();

        when(serviceRepository.findAllByOrderByServiceTypeAscServiceNameAsc()).thenReturn(List.of(mri, cbc));
        when(serviceRepository.findByIsActiveTrueOrderByServiceTypeAscServiceNameAsc()).thenReturn(List.of(cbc));

        List<AdminParaclinicalServiceResponse> all = service.listServices(
                new ParaclinicalServiceAdminService.Filter(false, null, null));
        assertThat(all).hasSize(2);
        assertThat(all).extracting(AdminParaclinicalServiceResponse::serviceCode)
                .containsExactly("CDHA-MRI-NAO", "XN-CBC");

        List<AdminParaclinicalServiceResponse> onlyImaging = service.listServices(
                new ParaclinicalServiceAdminService.Filter(false, "IMAGING", "mri"));
        assertThat(onlyImaging).singleElement().satisfies(item -> {
            assertThat(item.serviceCode()).isEqualTo("CDHA-MRI-NAO");
            assertThat(item.isActive()).isFalse();
            assertThat(item.requiresMediaAttachment()).isTrue();
        });

        List<AdminParaclinicalServiceResponse> activeOnly = service.listServices(
                new ParaclinicalServiceAdminService.Filter(true, null, null));
        assertThat(activeOnly).singleElement()
                .extracting(AdminParaclinicalServiceResponse::serviceCode)
                .isEqualTo("XN-CBC");
    }

    @Test
    @DisplayName("Creates a new CLS service normalized to uppercase and logs ADD audit")
    void createsServiceAndWritesAudit() {
        when(serviceRepository.existsByServiceCodeIgnoreCase("XN-CRP")).thenReturn(false);
        when(serviceRepository.save(any(ParaclinicalService.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        AdminParaclinicalServiceResponse created = service.createService(
                new CreateParaclinicalServiceRequest(
                        " xn-crp ",
                        " Định lượng CRP ",
                        "laboratory",
                        " Đánh giá viêm cấp ",
                        false),
                "usr_admin_01");

        assertThat(created.serviceCode()).isEqualTo("XN-CRP");
        assertThat(created.serviceName()).isEqualTo("Định lượng CRP");
        assertThat(created.serviceType()).isEqualTo("LABORATORY");
        assertThat(created.description()).isEqualTo("Đánh giá viêm cấp");
        assertThat(created.requiresMediaAttachment()).isFalse();
        assertThat(created.isActive()).isTrue();

        ArgumentCaptor<String> diffCaptor = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_admin_01"), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_PARACLINICAL_SERVICE), eq("XN-CRP"), diffCaptor.capture());
        assertThat(diffCaptor.getValue()).contains("XN-CRP").contains("LABORATORY");
    }

    @Test
    @DisplayName("Rejects duplicate service code with CLS_024 and invalid type with SYS_006")
    void rejectsDuplicateCodeAndInvalidType() {
        when(serviceRepository.existsByServiceCodeIgnoreCase("XN-CBC")).thenReturn(true);

        assertThatThrownBy(() -> service.createService(
                new CreateParaclinicalServiceRequest("xn-cbc", "Công thức máu", "LABORATORY", null, false),
                "usr_admin_01"))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getCode())
                .isEqualTo(ParaclinicalErrorCode.SERVICE_CODE_ALREADY_EXISTS.code());

        verify(audit).recordRefusal(eq("usr_admin_01"), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_PARACLINICAL_SERVICE), eq("XN-CBC"), anyString());
        verify(serviceRepository, never()).save(any());

        assertThatThrownBy(() -> service.createService(
                new CreateParaclinicalServiceRequest("CLS-NEW", "Test", "CARDIOLOGY", null, false),
                "usr_admin_01"))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getCode())
                .isEqualTo(SystemErrorCode.INVALID_PARAMETER.code());
    }

    @Test
    @DisplayName("Updates metadata and toggles isActive while writing UPDATE audit diff")
    void updatesMetadataAndTogglesActive() {
        ParaclinicalService existing = ParaclinicalService.builder()
                .serviceCode("CDHA-XQ-NGUC")
                .serviceName("Chụp X-quang ngực")
                .serviceType("IMAGING")
                .description("Mô tả cũ")
                .requiresMediaAttachment(true)
                .isActive(true)
                .build();
        when(serviceRepository.findById("CDHA-XQ-NGUC")).thenReturn(Optional.of(existing));
        when(serviceRepository.save(any(ParaclinicalService.class))).thenAnswer(inv -> inv.getArgument(0));

        AdminParaclinicalServiceResponse updated = service.updateService(
                "CDHA-XQ-NGUC",
                new UpdateParaclinicalServiceRequest(
                        "Chụp X-quang ngực thẳng",
                        null,
                        "Tư thế đứng thẳng",
                        true,
                        false),
                "usr_admin_01");

        assertThat(updated.serviceName()).isEqualTo("Chụp X-quang ngực thẳng");
        assertThat(updated.description()).isEqualTo("Tư thế đứng thẳng");
        assertThat(updated.isActive()).isFalse();

        ArgumentCaptor<String> diffCaptor = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_admin_01"), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_PARACLINICAL_SERVICE), eq("CDHA-XQ-NGUC"), diffCaptor.capture());
        assertThat(diffCaptor.getValue())
                .contains("serviceName")
                .contains("isActive");

        when(serviceRepository.findById("UNKNOWN")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateService(
                "UNKNOWN",
                new UpdateParaclinicalServiceRequest(null, null, null, null, false),
                "usr_admin_01"))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getCode())
                .isEqualTo(ParaclinicalErrorCode.SERVICE_NOT_FOUND.code());
    }
}
