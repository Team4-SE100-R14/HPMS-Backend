package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.dto.response.department.BulkBedImportResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.inpatient.Bed;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminBedServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-23T04:00:00Z");
    private static final String ADMIN_ID = "usr_admin_001";

    @Mock private BedRepository bedRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private AdminBedServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new AdminBedServiceImpl(bedRepository, departmentRepository, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
        when(bedRepository.save(any(Bed.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("Create bed succeeds for an active department with hasBeds=true")
    void createBedSucceeds() {
        Department ward = Department.builder()
                .departmentCode("DEP_CARDIO")
                .departmentName("Khoa Tim mạch")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_CARDIO")).thenReturn(Optional.of(ward));
        when(bedRepository.existsById("Bed-401A")).thenReturn(false);

        AdminBedResponse created = service.createBed(new CreateBedRequest("Bed-401A", "401", "DEP_CARDIO"), ADMIN_ID);

        assertThat(created.bedId()).isEqualTo("Bed-401A");
        assertThat(created.roomNumber()).isEqualTo("401");
        assertThat(created.departmentCode()).isEqualTo("DEP_CARDIO");
        assertThat(created.bedStatus()).isEqualTo("AVAILABLE");
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("Bed-401A"), anyString());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_007 when department has hasBeds=false")
    void createBedRefusedWhenHasBedsFalse() {
        Department lab = Department.builder()
                .departmentCode("DEP_LABORATORY")
                .departmentName("Khoa Xét nghiệm")
                .departmentType("PARACLINICAL")
                .hasBeds(false)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_LABORATORY")).thenReturn(Optional.of(lab));

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-LAB1", "L01", "DEP_LABORATORY"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_007"));
        verify(bedRepository, never()).save(any());
        verify(audit).recordRefusal(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("Bed-LAB1"), anyString());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_008 when department is inactive")
    void createBedRefusedWhenDepartmentInactive() {
        Department inactive = Department.builder()
                .departmentCode("DEP_OLD")
                .departmentName("Khoa Cũ")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(false)
                .build();
        when(departmentRepository.findById("DEP_OLD")).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-OLD1", "101", "DEP_OLD"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_008"));
        verify(bedRepository, never()).save(any());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_009 when bedId already exists")
    void createBedRefusedWhenDuplicateId() {
        Department ward = Department.builder()
                .departmentCode("DEP_INPATIENT")
                .departmentName("Khoa Nội trú")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));
        when(bedRepository.existsById("Bed-302A")).thenReturn(true);

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-302A", "302", "DEP_INPATIENT"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_009"));
        verify(bedRepository, never()).save(any());
    }

    @Test
    @DisplayName("Generate import template returns a valid XLSX with headers and sample rows")
    void generateImportTemplateReturnsValidXlsx() throws Exception {
        byte[] xlsx = service.generateImportTemplate();
        assertThat(xlsx).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("Mã giường");
            assertThat(wb.getSheetAt(0).getRow(0).getCell(1).getStringCellValue()).isEqualTo("Số phòng");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("Bed-101A");
        }
    }

    @Test
    @DisplayName("Import beds from XLSX creates valid rows and reports duplicate/invalid rows")
    void importBedsFromXlsxPartialSuccess() throws Exception {
        Department ward = Department.builder()
                .departmentCode("DEP_INPATIENT")
                .departmentName("Khoa Nội trú")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));
        Bed existing = Bed.builder().bedId("Bed-302A").roomNumber("302").department(ward).bedStatus("AVAILABLE").build();
        when(bedRepository.findAllById(any())).thenReturn(List.of(existing));
        when(bedRepository.saveAll(any())).thenAnswer(call -> call.getArgument(0));

        byte[] payload;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Beds");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("Mã giường");
            header.createCell(1).setCellValue("Số phòng");

            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("Bed-501A");
            r1.createCell(1).setCellValue(501);

            var r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("Bed-302A");
            r2.createCell(1).setCellValue("302");

            var r3 = sheet.createRow(3);
            r3.createCell(0).setCellValue("Bed-501A");
            r3.createCell(1).setCellValue("501");

            var r4 = sheet.createRow(4);
            r4.createCell(0).setCellValue("Bad Bed!");
            r4.createCell(1).setCellValue("502");

            wb.write(out);
            payload = out.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file", "beds.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", payload);

        BulkBedImportResponse result = service.importBeds("DEP_INPATIENT", file, ADMIN_ID);

        assertThat(result.totalRows()).isEqualTo(4);
        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.failedCount()).isEqualTo(3);
        assertThat(result.createdBeds()).singleElement().satisfies(bed -> {
            assertThat(bed.bedId()).isEqualTo("Bed-501A");
            assertThat(bed.roomNumber()).isEqualTo("501");
        });
        assertThat(result.errors()).hasSize(3);
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("DEP_INPATIENT"), anyString());
    }

    @Test
    @DisplayName("Import beds rejects unsupported file extension with DEP_011")
    void importBedsRejectsInvalidExtension() {
        Department ward = Department.builder()
                .departmentCode("DEP_INPATIENT")
                .departmentName("Khoa Nội trú")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));

        MockMultipartFile file = new MockMultipartFile(
                "file", "beds.txt", "text/plain", "Bed-1,101".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.importBeds("DEP_INPATIENT", file, ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_011"));
    }

    @Test
    @DisplayName("Import beds rejects department with hasBeds=false using DEP_007")
    void importBedsRejectsHasBedsFalse() {
        Department lab = Department.builder()
                .departmentCode("DEP_LABORATORY")
                .departmentName("Khoa Xét nghiệm")
                .departmentType("PARACLINICAL")
                .hasBeds(false)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_LABORATORY")).thenReturn(Optional.of(lab));

        MockMultipartFile file = new MockMultipartFile(
                "file", "beds.csv", "text/csv", "Mã giường,Số phòng\nBed-1,101".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.importBeds("DEP_LABORATORY", file, ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_007"));
    }
}
