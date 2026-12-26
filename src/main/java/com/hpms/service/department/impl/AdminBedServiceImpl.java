package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.dto.response.department.BulkBedImportResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.inpatient.Bed;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.DepartmentErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.service.department.AdminBedService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class AdminBedServiceImpl implements AdminBedService {

    private static final long MAX_IMPORT_BYTES = 2L * 1024 * 1024;
    private static final int MAX_IMPORT_ROWS = 500;
    private static final int BED_ID_MIN_LEN = 2;
    private static final int BED_ID_MAX_LEN = 50;
    private static final int ROOM_MAX_LEN = 50;
    private static final Pattern BED_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]+$");

    private final BedRepository bedRepository;
    private final DepartmentRepository departmentRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;

    public AdminBedServiceImpl(BedRepository bedRepository,
                               DepartmentRepository departmentRepository,
                               AccountAuditRecorder audit,
                               Clock clock,
                               PlatformTransactionManager transactionManager) {
        this.bedRepository = bedRepository;
        this.departmentRepository = departmentRepository;
        this.audit = audit;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public List<AdminBedResponse> listBeds(String departmentCode) {
        if (departmentCode != null && !departmentCode.isBlank()) {
            String normalized = departmentCode.strip();
            if (!departmentRepository.existsById(normalized)) {
                throw new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND);
            }
            return bedRepository.findByDepartmentCodeWithDepartment(normalized)
                    .stream()
                    .map(AdminBedServiceImpl::toResponse)
                    .toList();
        }
        return bedRepository.findAllWithDepartment()
                .stream()
                .map(AdminBedServiceImpl::toResponse)
                .toList();
    }

    @Override
    public AdminBedResponse createBed(CreateBedRequest request, String actorId) {
        String bedId = request.bedId().strip();
        String roomNumber = request.roomNumber().strip();
        String departmentCode = request.departmentCode().strip();

        Department department = requireBedEnabledDepartment(departmentCode, bedId, actorId);

        if (bedRepository.existsById(bedId)) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, bedId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_ID_EXISTS.code())
                            .put("reasonMessage", DepartmentErrorCode.BED_ID_EXISTS.message())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_ID_EXISTS);
        }

        Instant now = clock.instant();
        Bed saved = writeTransaction.execute(status -> {
            Bed entity = bedRepository.save(Bed.builder()
                    .bedId(bedId)
                    .roomNumber(roomNumber)
                    .department(department)
                    .bedStatus(BedStatus.AVAILABLE.name())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());

            audit.record(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, entity.getBedId(),
                    AuditJson.object()
                            .put("departmentCode", department.getDepartmentCode())
                            .put("roomNumber", entity.getRoomNumber())
                            .put("bedStatus", entity.getBedStatus())
                            .build());
            return entity;
        });

        return toResponse(saved);
    }

    @Override
    public BulkBedImportResponse importBeds(String departmentCode, MultipartFile file, String actorId) {
        String normalizedCode = departmentCode == null ? "" : departmentCode.strip();
        Department department = requireBedEnabledDepartment(normalizedCode, normalizedCode, actorId);

        if (file == null || file.isEmpty()) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_FILE_EMPTY);
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_TOO_LARGE);
        }

        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().strip();
        String lowerName = originalName.toLowerCase(Locale.ROOT);
        List<RawBedRow> rawRows;
        if (lowerName.endsWith(".csv")) {
            rawRows = parseCsv(file);
        } else if (lowerName.endsWith(".xlsx")) {
            rawRows = parseXlsx(file);
        } else {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_FILE_INVALID);
        }

        if (rawRows.isEmpty()) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_FILE_EMPTY,
                    "Tệp tải lên không có dòng dữ liệu giường bệnh nào.");
        }
        if (rawRows.size() > MAX_IMPORT_ROWS) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_TOO_LARGE);
        }

        List<String> candidateIds = rawRows.stream()
                .map(RawBedRow::bedId)
                .filter(id -> id != null && !id.isEmpty())
                .distinct()
                .toList();
        Set<String> existingBedIds = new HashSet<>();
        if (!candidateIds.isEmpty()) {
            bedRepository.findAllById(candidateIds).forEach(bed -> existingBedIds.add(bed.getBedId()));
        }

        List<RawBedRow> validRows = new ArrayList<>();
        List<BulkBedImportResponse.RowError> errors = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();

        for (RawBedRow row : rawRows) {
            String validationError = validateRow(row, seenInFile, existingBedIds);
            if (validationError != null) {
                errors.add(new BulkBedImportResponse.RowError(
                        row.rowNumber(), row.bedId(), row.roomNumber(), validationError));
            } else {
                seenInFile.add(row.bedId());
                validRows.add(row);
            }
        }

        List<AdminBedResponse> createdBeds = List.of();
        if (!validRows.isEmpty()) {
            Instant now = clock.instant();
            List<Bed> savedEntities = writeTransaction.execute(status -> {
                List<Bed> toSave = validRows.stream()
                        .map(row -> Bed.builder()
                                .bedId(row.bedId())
                                .roomNumber(row.roomNumber())
                                .department(department)
                                .bedStatus(BedStatus.AVAILABLE.name())
                                .createdAt(now)
                                .updatedAt(now)
                                .build())
                        .toList();
                List<Bed> saved = bedRepository.saveAll(toSave);

                audit.record(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD,
                        department.getDepartmentCode(),
                        AuditJson.object()
                                .put("departmentCode", department.getDepartmentCode())
                                .put("importSource", originalName.isEmpty() ? "excel" : originalName)
                                .put("totalRows", String.valueOf(rawRows.size()))
                                .put("createdCount", String.valueOf(saved.size()))
                                .put("failedCount", String.valueOf(errors.size()))
                                .build());
                return saved;
            });
            if (savedEntities != null) {
                createdBeds = savedEntities.stream().map(AdminBedServiceImpl::toResponse).toList();
            }
        }

        return new BulkBedImportResponse(
                department.getDepartmentCode(),
                department.getDepartmentName(),
                rawRows.size(),
                createdBeds.size(),
                errors.size(),
                createdBeds,
                errors
        );
    }

    @Override
    public byte[] generateImportTemplate() {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Danh sach giuong");

            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row header = sheet.createRow(0);
            Cell col0 = header.createCell(0);
            col0.setCellValue("Mã giường");
            col0.setCellStyle(headerStyle);
            Cell col1 = header.createCell(1);
            col1.setCellValue("Số phòng");
            col1.setCellStyle(headerStyle);

            String[][] samples = {
                    {"Bed-101A", "101"},
                    {"Bed-101B", "101"},
                    {"Bed-102A", "102"}
            };
            for (int i = 0; i < samples.length; i++) {
                Row row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(samples[i][0]);
                row.createCell(1).setCellValue(samples[i][1]);
            }

            sheet.setColumnWidth(0, 24 * 256);
            sheet.setColumnWidth(1, 18 * 256);

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Could not generate bed import Excel template", ex);
        }
    }

    private Department requireBedEnabledDepartment(String departmentCode, String auditTargetId, String actorId) {
        if (departmentCode.isBlank()) {
            throw new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND);
        }
        Department department = departmentRepository.findById(departmentCode)
                .orElseThrow(() -> new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND));

        if (!Boolean.TRUE.equals(department.getIsActive())) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, auditTargetId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_DEPARTMENT_INACTIVE.code())
                            .put("reasonMessage", DepartmentErrorCode.BED_DEPARTMENT_INACTIVE.message())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_DEPARTMENT_INACTIVE);
        }

        if (!Boolean.TRUE.equals(department.getHasBeds())) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, auditTargetId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS.code())
                            .put("reasonMessage", DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS.message())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS);
        }

        return department;
    }

    private List<RawBedRow> parseXlsx(MultipartFile file) {
        try (InputStream in = file.getInputStream(); XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            if (workbook.getNumberOfSheets() == 0) {
                return List.of();
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            List<List<String>> grid = new ArrayList<>();
            List<Integer> excelRowNumbers = new ArrayList<>();

            int lastRow = sheet.getLastRowNum();
            for (int r = sheet.getFirstRowNum(); r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                int lastCell = Math.min(Math.max(row.getLastCellNum(), 0), 10);
                List<String> cells = new ArrayList<>(lastCell);
                boolean hasAny = false;
                for (int c = 0; c < lastCell; c++) {
                    String value = formatter.formatCellValue(row.getCell(c)).strip();
                    if (!value.isEmpty()) {
                        hasAny = true;
                    }
                    cells.add(value);
                }
                if (hasAny) {
                    grid.add(cells);
                    excelRowNumbers.add(r + 1);
                }
            }
            return extractRows(grid, excelRowNumbers);
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_FILE_INVALID);
        }
    }

    private List<RawBedRow> parseCsv(MultipartFile file) {
        List<List<String>> grid = new ArrayList<>();
        List<Integer> rowNumbers = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (lineNum == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                if (line.isBlank()) {
                    continue;
                }
                List<String> cells = splitCsvLine(line);
                boolean hasAny = cells.stream().anyMatch(c -> !c.isEmpty());
                if (hasAny) {
                    grid.add(cells);
                    rowNumbers.add(lineNum);
                }
            }
            return extractRows(grid, rowNumbers);
        } catch (IOException ex) {
            throw new AppException(DepartmentErrorCode.BED_IMPORT_FILE_INVALID);
        }
    }

    private static List<String> splitCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        char delimiter = line.indexOf(';') >= 0 && line.indexOf(',') < 0 ? ';' : ',';
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == delimiter && !inQuotes) {
                out.add(current.toString().strip());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        out.add(current.toString().strip());
        return out;
    }

    private static List<RawBedRow> extractRows(List<List<String>> grid, List<Integer> rowNumbers) {
        if (grid.isEmpty()) {
            return List.of();
        }
        int bedCol = 0;
        int roomCol = 1;
        int startIndex = 0;

        List<String> firstRow = grid.get(0);
        int detectedBed = -1;
        int detectedRoom = -1;
        for (int c = 0; c < firstRow.size(); c++) {
            String header = normalizeHeader(firstRow.get(c));
            if (detectedBed < 0 && isBedHeader(header)) {
                detectedBed = c;
            } else if (detectedRoom < 0 && isRoomHeader(header)) {
                detectedRoom = c;
            }
        }
        if (detectedBed >= 0 || detectedRoom >= 0) {
            startIndex = 1;
            if (detectedBed >= 0) {
                bedCol = detectedBed;
            }
            if (detectedRoom >= 0) {
                roomCol = detectedRoom;
            }
        }

        List<RawBedRow> rows = new ArrayList<>();
        for (int i = startIndex; i < grid.size(); i++) {
            List<String> cells = grid.get(i);
            String bedId = bedCol < cells.size() ? cells.get(bedCol).strip() : "";
            String room = roomCol < cells.size() ? cells.get(roomCol).strip() : "";
            if (bedId.isEmpty() && room.isEmpty()) {
                continue;
            }
            rows.add(new RawBedRow(rowNumbers.get(i), bedId, room));
        }
        return rows;
    }

    private static String normalizeHeader(String raw) {
        if (raw == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(raw.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "").replace('đ', 'd');
    }

    private static boolean isBedHeader(String normalized) {
        return normalized.contains("ma giuong")
                || normalized.equals("bedid")
                || normalized.equals("bed_id")
                || normalized.equals("bed id")
                || normalized.equals("bed")
                || normalized.equals("giuong");
    }

    private static boolean isRoomHeader(String normalized) {
        return normalized.contains("so phong")
                || normalized.equals("phong")
                || normalized.equals("roomnumber")
                || normalized.equals("room_number")
                || normalized.equals("room number")
                || normalized.equals("room");
    }

    private static String validateRow(RawBedRow row, Set<String> seenInFile, Set<String> existingBedIds) {
        String bedId = row.bedId();
        String room = row.roomNumber();
        if (bedId.isEmpty()) {
            return "Mã giường bệnh không được để trống.";
        }
        if (bedId.length() < BED_ID_MIN_LEN || bedId.length() > BED_ID_MAX_LEN) {
            return "Mã giường bệnh phải từ 2 đến 50 ký tự.";
        }
        if (!BED_ID_PATTERN.matcher(bedId).matches()) {
            return "Mã giường bệnh chỉ được chứa chữ cái, chữ số, dấu gạch dưới hoặc dấu gạch ngang.";
        }
        if (room.isEmpty()) {
            return "Số phòng không được để trống.";
        }
        if (room.length() > ROOM_MAX_LEN) {
            return "Số phòng không được vượt quá 50 ký tự.";
        }
        if (seenInFile.contains(bedId)) {
            return "Mã giường bệnh bị trùng lặp trong tệp tải lên.";
        }
        if (existingBedIds.contains(bedId)) {
            return DepartmentErrorCode.BED_ID_EXISTS.message();
        }
        return null;
    }

    private record RawBedRow(int rowNumber, String bedId, String roomNumber) {
    }

    private static AdminBedResponse toResponse(Bed bed) {
        return new AdminBedResponse(
                bed.getBedId(),
                bed.getRoomNumber(),
                bed.getDepartment().getDepartmentCode(),
                bed.getDepartment().getDepartmentName(),
                bed.getBedStatus(),
                bed.getCreatedAt(),
                bed.getUpdatedAt()
        );
    }
}
