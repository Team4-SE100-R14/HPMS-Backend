package com.hpms.controller.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse.DepartmentRooms;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.BedBoardService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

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

@ControllerSliceTest(BedBoardController.class)
class BedBoardControllerTest {

    private static final String URL = "/api/v1/beds";
    private static final Instant MEASURED_AT = Instant.parse("2026-12-05T01:45:00Z");

    private static final BedCardResponse CRITICAL_CARD = new BedCardResponse("Bed-302A", "302A", BedStatus.OCCUPIED,
            BedCardStatus.CRITICAL, "BA-26-0001", "BN-26-0901", "Nguyễn Văn An", MEASURED_AT,
            List.of(new VitalReading("SPO2", "88", "RED")));

    private static final BedDetailResponse DETAIL = new BedDetailResponse("Bed-302A", "302A", BedStatus.OCCUPIED,
            BedCardStatus.CRITICAL, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "BA-26-0001", "BN-26-0901",
            "Nguyễn Văn An", new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"), "Viêm phổi", MEASURED_AT, 3L,
            MEASURED_AT, MEASURED_AT, List.of(new VitalReading("SPO2", "88", "RED")),
            "079xxxxxx123", "090xxxx567", "DN4791234567890", "Nguyễn Thị Bình", "091xxxx999");

    @Autowired private MockMvc mockMvc;
    @MockitoBean private BedBoardService bedBoardService;

    @Test
    @DisplayName("A nurse reads the board: the cards, and nothing cacheable")
    void nurseReadsTheBoard() throws Exception {
        when(bedBoardService.listBeds(any(), any(), any(), any())).thenReturn(List.of(CRITICAL_CARD));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].bedId").value("Bed-302A"))
                .andExpect(jsonPath("$.data[0].bedLabel").value("302A"))
                .andExpect(jsonPath("$.data[0].bedStatus").value("OCCUPIED"))
                .andExpect(jsonPath("$.data[0].cardStatus").value("CRITICAL"))
                .andExpect(jsonPath("$.data[0].readings[0].level").value("RED"));
    }

    @Test
    @DisplayName("The department, the room and the status asked for are handed to the service, blanks as none")
    void parametersReachTheService() throws Exception {
        when(bedBoardService.listBeds(any(), any(), any(), any())).thenReturn(List.of());

        mockMvc.perform(get(URL).param("department", " DEP_INPATIENT ").param("room", " 302 ").param("status", "MAINTENANCE")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk());
        mockMvc.perform(get(URL).param("department", " ").param("room", " ").param("status", " ")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk());

        verify(bedBoardService).listBeds(any(), eq("DEP_INPATIENT"), eq("302"), eq(BedStatus.MAINTENANCE));
        verify(bedBoardService).listBeds(any(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("A status that is not AVAILABLE, OCCUPIED or MAINTENANCE is a 400 and the service is not called")
    void unknownStatus() throws Exception {
        for (String invalid : new String[]{"FREE", "PENDING_DISINFECTION", "occupied"}) {
            mockMvc.perform(get(URL).param("status", invalid).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(bedBoardService);
    }

    @Test
    @DisplayName("A department that is not the caller's is answered 403 with INP_011")
    void foreignDepartment() throws Exception {
        when(bedBoardService.listBeds(any(), eq("DEP_CARDIOLOGY"), any(), any()))
                .thenThrow(new AppException(InpatientErrorCode.BED_DEPARTMENT_FORBIDDEN));

        mockMvc.perform(get(URL).param("department", "DEP_CARDIOLOGY")
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("INP_011"));
    }

    @Test
    @DisplayName("The filters carry the departments of the caller with their rooms, and nothing cacheable")
    void readsTheFilters() throws Exception {
        when(bedBoardService.getFilters(any())).thenReturn(new BedFilterResponse(List.of(
                new DepartmentRooms("DEP_INPATIENT", "Khoa Nội tổng hợp", List.of("301", "302")))));

        mockMvc.perform(get(URL + "/filters").with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.departments[0].departmentCode").value("DEP_INPATIENT"))
                .andExpect(jsonPath("$.data.departments[0].departmentName").value("Khoa Nội tổng hợp"))
                .andExpect(jsonPath("$.data.departments[0].rooms[1]").value("302"));
    }

    @Test
    @DisplayName("The detail of a bed carries the room, the doctor in charge and the days in hospital")
    void readsOneBed() throws Exception {
        when(bedBoardService.getBed(any(), eq("Bed-302A"))).thenReturn(DETAIL);

        mockMvc.perform(get(URL + "/Bed-302A").with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.roomNumber").value("302"))
                .andExpect(jsonPath("$.data.attendingDoctor.staffId").value("NV-26-0005"))
                .andExpect(jsonPath("$.data.daysInHospital").value(3));
    }

    @Test
    @DisplayName("A bed that is not found, or not the caller's, is answered 404 with INP_010")
    void bedNotFound() throws Exception {
        when(bedBoardService.getBed(any(), eq("Bed-999")))
                .thenThrow(new AppException(InpatientErrorCode.BED_NOT_FOUND));

        mockMvc.perform(get(URL + "/Bed-999").with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));
    }

    @Test
    @DisplayName("Without a token the answer is 401")
    void noToken() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL + "/Bed-302A")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL + "/filters")).andExpect(status().isUnauthorized());

        verifyNoInteractions(bedBoardService);
    }

    @Test
    @DisplayName("Only nurses and doctors may read the board: every other role is refused with 403")
    void onlyNursesAndDoctors() throws Exception {
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(get(URL + "/Bed-302A").with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(get(URL + "/filters").with(TestTokens.access(role))).andExpect(status().isForbidden());
        }

        verifyNoInteractions(bedBoardService);
    }
}
