package com.hpms.controller.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.service.inpatient.InpatientQueueService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(InpatientQueueController.class)
class InpatientQueueControllerTest {

    private static final String URL = "/api/v1/inpatient-records/queue";

    private static final InpatientQueueItemResponse WAITING = new InpatientQueueItemResponse(
            "BA-26-0059", "BN-26-0901", "Nguyễn Văn An", "DEP_INPATIENT", "Khoa Nội tổng hợp",
            "Viêm phổi cộng đồng mức độ vừa", "J18", new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"),
            Instant.parse("2026-12-05T03:20:00Z"), 95);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InpatientQueueService queueService;

    @Test
    @DisplayName("A nurse reads the waiting patients: the page, its meta, and nothing cacheable")
    void nurseReadsTheQueue() throws Exception {
        when(queueService.listWaitingQueue(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(WAITING), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0059"))
                .andExpect(jsonPath("$.data[0].attendingDoctor.staffId").value("NV-26-0005"))
                .andExpect(jsonPath("$.data[0].waitingMinutes").value(95))
                .andExpect(jsonPath("$.pagination.totalElements").value(1))
                .andExpect(jsonPath("$.pagination.page").value(0));
    }

    @Test
    @DisplayName("The caller, the department and the page asked for are handed to the service")
    void parametersReachTheService() throws Exception {
        when(queueService.listWaitingQueue(any(), any(), any())).thenReturn(Page.empty());

        mockMvc.perform(get(URL).param("department", " DEP_INPATIENT ").param("page", "2").param("size", "5")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(queueService).listWaitingQueue(any(), eq("DEP_INPATIENT"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    @DisplayName("Without parameters the first page of the default size is read, for every department")
    void defaultsAreTheFirstPage() throws Exception {
        when(queueService.listWaitingQueue(any(), any(), any())).thenReturn(Page.empty());

        mockMvc.perform(get(URL).param("department", " ").with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(queueService).listWaitingQueue(any(), isNull(), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("A page or a size out of range is a 400 and the service is not called")
    void invalidPaging() throws Exception {
        for (String[] invalid : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "101"}}) {
            mockMvc.perform(get(URL).param(invalid[0], invalid[1]).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(queueService);
    }

    @Test
    @DisplayName("A department that is not the caller's is answered 403 with ENC_005")
    void foreignDepartment() throws Exception {
        when(queueService.listWaitingQueue(any(), eq("DEP_CARDIOLOGY"), any()))
                .thenThrow(new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN));

        mockMvc.perform(get(URL).param("department", "DEP_CARDIOLOGY")
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_005"));
    }

    @Test
    @DisplayName("Without a token the answer is 401")
    void noToken() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(queueService);
    }

    @Test
    @DisplayName("Only nurses and doctors may read the queue: every other role is refused with 403")
    void onlyNursesAndDoctors() throws Exception {
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }

        verifyNoInteractions(queueService);
    }
}
