package com.hpms.controller.encounter;

import com.hpms.dto.response.encounter.Icd10SuggestionResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.encounter.Icd10SearchService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(Icd10Controller.class)
class Icd10ControllerTest {

    private static final String SEARCH = "/api/v1/icd10/search";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private Icd10SearchService searchService;

    @Test
    @DisplayName("A doctor searches: 200 with the codes and names, nothing cacheable, the default limit when none is given")
    void search() throws Exception {
        when(searchService.search(eq("viem phoi"), anyInt())).thenReturn(List.of(
                new Icd10SuggestionResponse("J12", "Viêm phổi do virus", "Viral pneumonia", "Bệnh hệ hô hấp"),
                new Icd10SuggestionResponse("J18", "Viêm phổi, tác nhân không xác định",
                        "Pneumonia, organism unspecified", "Bệnh hệ hô hấp")));

        mockMvc.perform(get(SEARCH).param("q", "viem phoi").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Kết quả tra cứu ICD-10"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].icd10Code").value("J12"))
                .andExpect(jsonPath("$.data[1].icd10Code").value("J18"))
                .andExpect(jsonPath("$.data[1].diseaseNameVi").value("Viêm phổi, tác nhân không xác định"))
                .andExpect(jsonPath("$.data[1].diseaseNameEn").value("Pneumonia, organism unspecified"))
                .andExpect(jsonPath("$.data[1].specialtyGroup").value("Bệnh hệ hô hấp"));

        verify(searchService).search("viem phoi", 10);
    }

    @Test
    @DisplayName("The limit the caller asks for is passed on")
    void limitIsPassedOn() throws Exception {
        when(searchService.search(anyString(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get(SEARCH).param("q", "tang").param("limit", "5").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk());

        verify(searchService).search("tang", 5);
    }

    @Test
    @DisplayName("Nothing found is still 200, with the message the use case asks for and an empty list")
    void nothingFound() throws Exception {
        when(searchService.search(anyString(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get(SEARCH).param("q", "khongco").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message")
                        .value("Không tìm thấy mã bệnh ICD-10 chuẩn. Vui lòng thử lại từ khóa khác"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("A text that is too short is a 400 with SYS_006, and a request with no text is a 400 too")
    void tooShortOrMissing() throws Exception {
        when(searchService.search(eq("a"), anyInt())).thenThrow(new AppException(SystemErrorCode.INVALID_PARAMETER,
                "Từ khóa tra cứu ICD-10 phải có ít nhất 2 ký tự chữ hoặc số"));

        mockMvc.perform(get(SEARCH).param("q", "a").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_006"));
        // no text at all reaches the service as an empty text, which it refuses
        when(searchService.search(eq(""), anyInt())).thenThrow(new AppException(SystemErrorCode.INVALID_PARAMETER,
                "Từ khóa tra cứu ICD-10 phải có ít nhất 2 ký tự chữ hoặc số"));
        mockMvc.perform(get(SEARCH).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_006"));
    }

    @Test
    @DisplayName("Only a doctor searches: others get 403, without a token it is 401, and the service is not reached")
    void onlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get(SEARCH).param("q", "tang").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(SEARCH).param("q", "tang")).andExpect(status().isUnauthorized());

        verifyNoInteractions(searchService);
    }
}
