package com.hpms.controller.paraclinical;

import com.hpms.dto.request.paraclinical.SaveResultRequest;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailUpdateResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.dto.response.paraclinical.MediaAttachmentResponse;
import com.hpms.service.paraclinical.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalAttachmentService;
import com.hpms.service.paraclinical.ParaclinicalWorkflowService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(ParaclinicalWorkController.class)
class ParaclinicalWorkControllerTest {

    private static final String LINE = "CTCLS-26-0001";
    private static final String BASE = "/api/v1/paraclinical/details/" + LINE;
    private static final ParaclinicalDetailUpdateResponse UPDATED = new ParaclinicalDetailUpdateResponse(
            "CLS-26-0001", "PROCESSING",
            new ParaclinicalDetailResponse(LINE, "XN-CBC", "Công thức máu", "LABORATORY", "PROCESSING", null, null,
                    Instant.parse("2026-11-16T03:00:00Z"), null, "NV-26-0002", "KTV Trần", List.of()));
    private static final WorklistItemResponse ITEM = new WorklistItemResponse(LINE, "CLS-26-0001", "XN-CBC",
            "Công thức máu", "LABORATORY", "PENDING", "BN-26-0001", "Nguyễn Văn A", "Nghi ngờ viêm phổi", "NV-26-0001",
            "BS. Lê", Instant.parse("2026-11-16T02:00:00Z"), null, null, null);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ParaclinicalWorkflowService workflowService;
    @MockitoBean private ParaclinicalAttachmentService attachmentService;

    @Test
    @DisplayName("The worklist should pass its filters and page to the service and answer with pagination, uncached")
    void worklist() throws Exception {
        when(workflowService.worklist(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(ITEM), PageRequest.of(1, 5), 6));

        mockMvc.perform(get("/api/v1/paraclinical/worklist?type=IMAGING&status=PENDING&page=1&size=5")
                        .with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].patientName").value("Nguyễn Văn A"))
                .andExpect(jsonPath("$.pagination.totalElements").value(6))
                .andExpect(jsonPath("$.pagination.hasPrevious").value(true));

        verify(workflowService).worklist(ParaclinicalServiceType.IMAGING, ParaclinicalStatus.PENDING, PageRequest.of(1, 5));
    }

    @Test
    @DisplayName("A bad filter or page size should be refused with 400 before the service is called")
    void worklistValidation() throws Exception {
        for (String query : List.of("type=BLOOD", "status=DONE", "size=0", "size=101", "page=-1")) {
            mockMvc.perform(get("/api/v1/paraclinical/worklist?" + query)
                            .with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(workflowService);
    }

    @Test
    @DisplayName("Every role but technician should be refused with 403 on the worklist")
    void worklistRoles() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.ADMIN, Role.PATIENT)) {
            mockMvc.perform(get("/api/v1/paraclinical/worklist").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/paraclinical/worklist")).andExpect(status().isUnauthorized());
        verifyNoInteractions(workflowService);
    }

    @Test
    @DisplayName("Taking a line should pass the caller to the service and answer uncached")
    void accept() throws Exception {
        when(workflowService.accept(LINE, TestTokens.USER_ID)).thenReturn(Idempotent.fresh(UPDATED));

        mockMvc.perform(post(BASE + "/accept").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderStatus").value("PROCESSING"));
    }

    @Test
    @DisplayName("A refusal of the service should keep its code and status, for a doctor as for anyone")
    void refusal() throws Exception {
        when(workflowService.accept(any(), any())).thenThrow(new AppException(ParaclinicalErrorCode.TECHNICIAN_ONLY));

        mockMvc.perform(post(BASE + "/accept").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLS_006"))
                .andExpect(jsonPath("$.message").value("Chỉ Kỹ thuật viên CLS mới có quyền tiếp nhận dịch vụ"));
    }

    @Test
    @DisplayName("Saving a result should pass both texts to the service; more than 2000 characters is refused with 400")
    void saveResult() throws Exception {
        when(workflowService.saveResult(any(), any(), any())).thenReturn(Idempotent.fresh(UPDATED));

        mockMvc.perform(post(BASE + "/result").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantitativeResult\":\"HGB 145 g/L\",\"qualitativeConclusion\":null}"))
                .andExpect(status().isOk());
        verify(workflowService).saveResult(LINE, new SaveResultRequest("HGB 145 g/L", null), TestTokens.USER_ID);

        mockMvc.perform(post(BASE + "/result").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantitativeResult\":\"" + "x".repeat(2001) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Announcing a file should be refused with 400 for a missing type, a zero size or a blank name")
    void initiateValidation() throws Exception {
        for (String body : List.of(
                "{\"fileName\":\"a.pdf\",\"sizeBytes\":10}",
                "{\"fileName\":\"a.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":0}",
                "{\"fileName\":\"  \",\"contentType\":\"application/pdf\",\"sizeBytes\":10}",
                "{\"fileName\":\"a.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":-5}")) {
            mockMvc.perform(post(BASE + "/attachments/initiate").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(attachmentService);
    }

    @Test
    @DisplayName("Completing needs a key and a name, and an upload needs its key and id to be aborted")
    void completeAndAbortValidation() throws Exception {
        mockMvc.perform(post(BASE + "/attachments/complete").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"originalFileName\":\"a.pdf\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/attachments/complete").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"k\",\"originalFileName\":\"a.pdf\",\"parts\":[{\"partNumber\":1}]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/attachments/abort").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(attachmentService);
    }

    @Test
    @DisplayName("Removing an attachment and asking for a view URL should pass the ids and the caller on")
    void deleteAndDownload() throws Exception {
        when(attachmentService.downloadUrl(LINE, "att_1", TestTokens.USER_ID))
                .thenReturn(new AttachmentDownloadResponse("https://store.test/x", "a.pdf", "application/pdf", 300));

        mockMvc.perform(delete(BASE + "/attachments/att_1").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN)))
                .andExpect(status().isOk());
        verify(attachmentService).delete(eq(LINE), eq("att_1"), eq(TestTokens.USER_ID));

        mockMvc.perform(get(BASE + "/attachments/att_1/download-url").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300));
    }

    @Test
    @DisplayName("A request without a token should be refused with 401 on every route")
    void anonymous() throws Exception {
        mockMvc.perform(post(BASE + "/accept")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(BASE + "/result").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/attachments/att_1/download-url")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A retried intake, result or file completion should answer 200 with the replay header")
    void replays() throws Exception {
        MediaAttachmentResponse attachment = new MediaAttachmentResponse("att_1", "a.pdf", "application/pdf", 10,
                Instant.parse("2026-11-16T03:00:00Z"), "NV-26-0002");
        when(workflowService.accept(any(), any())).thenReturn(Idempotent.replay(UPDATED));
        when(workflowService.saveResult(any(), any(), any())).thenReturn(Idempotent.replay(UPDATED));
        when(attachmentService.complete(any(), any(), any())).thenReturn(Idempotent.replay(attachment));

        mockMvc.perform(post(BASE + "/accept").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN)))
                .andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));
        mockMvc.perform(post(BASE + "/result").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantitativeResult\":\"HGB 145\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));
        mockMvc.perform(post(BASE + "/attachments/complete").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"originalFileName\":\"a.pdf\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.attachmentId").value("att_1"));
    }

    @Test
    @DisplayName("The first completion of a file should answer 201 without the replay header")
    void firstCompletionIsCreated() throws Exception {
        when(attachmentService.complete(any(), any(), any())).thenReturn(Idempotent.fresh(
                new MediaAttachmentResponse("att_1", "a.pdf", "application/pdf", 10,
                        Instant.parse("2026-11-16T03:00:00Z"), "NV-26-0002")));

        mockMvc.perform(post(BASE + "/attachments/complete").with(TestTokens.access(Role.PARACLINICAL_TECHNICIAN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"originalFileName\":\"a.pdf\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
    }
}
