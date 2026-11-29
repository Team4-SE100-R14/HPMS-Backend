package com.hpms.controller.prescription;

import com.hpms.dto.response.prescription.MedicationSuggestionResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.prescription.MedicationSearchService;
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

@ControllerSliceTest(MedicationController.class)
class MedicationControllerTest {

    private static final String SEARCH = "/api/v1/medications/search";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private MedicationSearchService searchService;

    @Test
    @DisplayName("A doctor searches: 200 with the medications, nothing cacheable, the default limit when none is given")
    void search() throws Exception {
        when(searchService.search(eq("Panadol"), anyInt())).thenReturn(List.of(
                new MedicationSuggestionResponse("TH-0007", "TH-0007", "Panadol 500mg", "Paracetamol", "Viên nén",
                        "500", "mg", "Uống")));

        mockMvc.perform(get(SEARCH).param("q", "Panadol").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Kết quả tìm thuốc trong danh mục"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].medicationId").value("TH-0007"))
                .andExpect(jsonPath("$.data[0].medicationCode").value("TH-0007"))
                .andExpect(jsonPath("$.data[0].commercialName").value("Panadol 500mg"))
                .andExpect(jsonPath("$.data[0].activeIngredient").value("Paracetamol"))
                .andExpect(jsonPath("$.data[0].dosageForm").value("Viên nén"))
                .andExpect(jsonPath("$.data[0].dosageStrength").value("500"))
                .andExpect(jsonPath("$.data[0].unitOfMeasure").value("mg"))
                .andExpect(jsonPath("$.data[0].administrationRoute").value("Uống"));

        verify(searchService).search("Panadol", 10);
    }

    @Test
    @DisplayName("The limit the caller asks for is passed on")
    void limitIsPassedOn() throws Exception {
        when(searchService.search(anyString(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get(SEARCH).param("q", "para").param("limit", "5").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk());

        verify(searchService).search("para", 5);
    }

    @Test
    @DisplayName("Nothing found is still 200, with the message of the use case and an empty list")
    void nothingFound() throws Exception {
        when(searchService.search(anyString(), anyInt())).thenReturn(List.of());

        mockMvc.perform(get(SEARCH).param("q", "khongco").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Không tìm thấy thuốc nào trong danh mục khớp với từ khóa. "
                        + "Vui lòng kiểm tra chính tả hoặc hoạt chất."))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("A text that is too short, or no text at all, is a 400 with SYS_006")
    void tooShort() throws Exception {
        when(searchService.search(eq("a"), anyInt())).thenThrow(new AppException(SystemErrorCode.INVALID_PARAMETER,
                "Từ khóa tìm thuốc phải có ít nhất 2 ký tự chữ hoặc số"));
        when(searchService.search(eq(""), anyInt())).thenThrow(new AppException(SystemErrorCode.INVALID_PARAMETER,
                "Từ khóa tìm thuốc phải có ít nhất 2 ký tự chữ hoặc số"));

        mockMvc.perform(get(SEARCH).param("q", "a").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_006"));
        mockMvc.perform(get(SEARCH).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_006"));
    }

    @Test
    @DisplayName("Only a doctor searches the formulary: others get 403, without a token it is 401")
    void onlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get(SEARCH).param("q", "para").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(SEARCH).param("q", "para")).andExpect(status().isUnauthorized());

        verifyNoInteractions(searchService);
    }
}
