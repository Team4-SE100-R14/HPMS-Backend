package com.hpms.service.report.export;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.BedUsageItem;
import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.dto.response.report.MedicationSafetyReportResponse;
import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.dto.response.report.PatientVolumeReportResponse.LabelCount;
import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.enums.ReportAggregation;
import com.hpms.enums.ReportCode;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.service.report.BedCapacityReportService;
import com.hpms.service.report.IcdFrequencyReportService;
import com.hpms.service.report.MedicationSafetyReportService;
import com.hpms.service.report.PatientVolumeReportService;
import com.hpms.service.report.VitalTrendReportService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.IntFunction;

/**
 * Turns a report into a {@link ReportDocument} by running it through the same service that answers its endpoint, as the
 * caller, so scope, roles and validation are the report's own. The audit trail and the bed history are not read whole:
 * their rows are fetched a page at a time as the exporter asks for them.
 */
@Component
public class ReportDocumentFactory {

    private static final List<String> METRIC_HEADERS = List.of("Chỉ số", "Giá trị");

    private final PatientVolumeReportService patientVolume;
    private final BedCapacityReportService bedCapacity;
    private final IcdFrequencyReportService icdFrequency;
    private final VitalTrendReportService vitalTrends;
    private final MedicationSafetyReportService medicationSafety;
    private final AuditLogReportService auditLogs;

    public ReportDocumentFactory(PatientVolumeReportService patientVolume, BedCapacityReportService bedCapacity,
                                 IcdFrequencyReportService icdFrequency, VitalTrendReportService vitalTrends,
                                 MedicationSafetyReportService medicationSafety, AuditLogReportService auditLogs) {
        this.patientVolume = patientVolume;
        this.bedCapacity = bedCapacity;
        this.icdFrequency = icdFrequency;
        this.vitalTrends = vitalTrends;
        this.medicationSafety = medicationSafety;
        this.auditLogs = auditLogs;
    }

    public ReportDocument build(ReportCode report, ExportReportRequest r, Caller caller) {
        List<ReportDocument.Section> sections = switch (report) {
            case PATIENT_VOLUME -> patientVolume(r);
            case BED_CAPACITY -> bedCapacity(r);
            case ICD_FREQUENCY -> icdFrequency(r, caller);
            case VITAL_TRENDS -> vitalTrends(r, caller);
            case MEDICATION_SAFETY -> medicationSafety(r, caller);
            case AUDIT_LOGS -> auditLogs(r);
        };
        return new ReportDocument(report.code(), report.title(), filterLines(r), sections);
    }

    // ------------------------------------------------------------------ 01A

    private List<ReportDocument.Section> patientVolume(ExportReportRequest r) {
        PatientVolumeReportResponse report = patientVolume.generate(require(r.from()), require(r.to()),
                require(r.mode() == null ? ReportAggregation.MONTH : r.mode()));
        List<ReportDocument.Section> sections = new ArrayList<>();
        sections.add(ReportDocument.Section.of("Tổng quan", METRIC_HEADERS, List.of(
                row("Bệnh nhân duy nhất", report.uniquePatients()),
                row("Lượt khám ngoại trú", report.outpatientVisits()),
                row("Lượt nhập viện nội trú", report.inpatientAdmissions()))));
        sections.add(labelSection("Độ tuổi", report.ageGroups()));
        sections.add(labelSection("Giới tính", report.genders()));
        sections.add(labelSection("Kết quả tiếp nhận", report.outcomes()));
        sections.add(ReportDocument.Section.of("Theo kỳ", List.of("Kỳ", "Bệnh nhân duy nhất", "Lượt tiếp nhận"),
                report.periods().stream().map(p -> row(p.period(), p.uniquePatients(), p.intakes())).toList()));
        return sections;
    }

    private static ReportDocument.Section labelSection(String title, List<LabelCount> items) {
        return ReportDocument.Section.of(title, List.of("Nhóm", "Số bệnh nhân"),
                items.stream().map(i -> row(i.label(), i.count())).toList());
    }

    // ------------------------------------------------------------------ 01B

    private List<ReportDocument.Section> bedCapacity(ExportReportRequest r) {
        BedCapacityReportResponse report = bedCapacity.generate(r.department());
        var counts = report.statusCounts();
        return List.of(
                ReportDocument.Section.of("Tổng quan", METRIC_HEADERS, List.of(
                        row("Phạm vi", report.department()),
                        row("Thời điểm chụp dữ liệu", report.snapshotAt()),
                        row("Tổng số giường", report.totalBeds()),
                        row("Giường trống", counts == null ? null : counts.available()),
                        row("Giường đang sử dụng", counts == null ? null : counts.occupied()),
                        row("Giường chờ khử khuẩn", counts == null ? null : counts.pendingDisinfection()),
                        row("Giường bảo trì", counts == null ? null : counts.maintenance()),
                        row("Tỷ lệ lấp đầy (%)", report.occupancyRate() == null ? "không khả dụng" : report.occupancyRate()),
                        row("Thời gian nằm viện trung bình (ngày)",
                                report.averageStayDays() == null ? "không khả dụng" : report.averageStayDays()),
                        row("Số hồ sơ dùng để tính", report.stayRecords()))),
                ReportDocument.Section.of("Theo khoa", List.of("Mã khoa", "Tên khoa", "Tổng giường", "Trống",
                                "Đang sử dụng", "Chờ khử khuẩn", "Bảo trì", "Tỷ lệ lấp đầy (%)"),
                        report.departments().stream().map(d -> row(d.departmentCode(), d.departmentName(),
                                d.totalBeds(), d.statusCounts().available(), d.statusCounts().occupied(),
                                d.statusCounts().pendingDisinfection(), d.statusCounts().maintenance(),
                                d.occupancyRate())).toList()),
                new ReportDocument.Section("Lịch sử sử dụng giường",
                        List.of("Mã", "Giường", "Phòng", "Khoa", "Hồ sơ nội trú", "Bệnh nhân", "Bắt đầu", "Kết thúc",
                                "Lý do kết thúc"),
                        () -> new PagedRows<BedUsageItem>(page -> bedCapacity.usageHistory(r.department(),
                                PageRequest.of(page, ReportConstants.EXPORT_PAGE_SIZE)), i -> row(i.historyId(),
                                i.bedId(), i.roomNumber(), i.departmentCode(), i.inpatientId(), i.patientId(),
                                i.startTime(), i.endTime(), i.releaseReason()))));
    }

    // ------------------------------------------------------------------ 02

    private List<ReportDocument.Section> icdFrequency(ExportReportRequest r, Caller caller) {
        IcdFrequencyReportResponse report = icdFrequency.generate(require(r.from()), require(r.to()), r.gender(),
                r.ageGroup(), r.top() == null ? ReportConstants.TOP_SMALL : r.top(), caller.userId());
        return List.of(
                ReportDocument.Section.of("Tổng quan", METRIC_HEADERS, List.of(
                        row("Ca có mã ICD-10 hợp lệ", report.validCases()),
                        row("Ca chưa ánh xạ được mã ICD-10", report.unmappedCases()))),
                ReportDocument.Section.of("Xếp hạng bệnh", List.of("Hạng", "Mã ICD-10", "Tên bệnh", "Số ca", "Tỷ lệ (%)"),
                        report.items().stream().map(i -> row(i.rank(), i.icd10Code(), i.diseaseNameVi(), i.caseCount(),
                                i.percentage())).toList()));
    }

    // ------------------------------------------------------------------ 03

    private List<ReportDocument.Section> vitalTrends(ExportReportRequest r, Caller caller) {
        VitalTrendReportResponse report = vitalTrends.generate(r.patientId(), r.parameters(),
                require(r.resolution()), caller.userId());
        List<ReportDocument.Section> sections = new ArrayList<>();
        for (VitalTrendReportResponse.Series s : report.series()) {
            var range = s.referenceRange();
            sections.add(ReportDocument.Section.of(s.parameter() + " - tổng hợp theo kỳ",
                    List.of("Kỳ", "Số lần đo", "Trung bình", "Nhỏ nhất", "Lớn nhất", "Số lần đo từng cảnh báo"),
                    s.buckets().stream().map(b -> row(b.period(), b.count(), b.average(), b.min(), b.max(),
                            b.alertedCount())).toList()));
            List<List<Object>> points = new ArrayList<>(s.points().stream()
                    .map(p -> row(p.time(), p.value(), p.alerted() ? "có" : "không")).toList());
            if (range != null) {
                points.add(0, row("Ngưỡng tham chiếu", "đỏ thấp ≤ " + range.redLowMax() + "; vàng thấp ≤ "
                        + range.yellowLowMax() + "; vàng cao ≥ " + range.yellowHighMin() + "; đỏ cao ≥ "
                        + range.redHighMin(), ""));
            }
            if (s.message() != null) {
                points.add(0, row("Lưu ý", s.message(), ""));
            }
            sections.add(ReportDocument.Section.of(s.parameter() + " - các lần đo",
                    List.of("Thời điểm", "Giá trị", "Từng gây cảnh báo"), points));
        }
        return sections;
    }

    // ------------------------------------------------------------------ 04

    private List<ReportDocument.Section> medicationSafety(ExportReportRequest r, Caller caller) {
        MedicationSafetyReportResponse m = medicationSafety.generate(caller, require(r.from()), require(r.to()),
                r.severity(), r.doctorId(), r.medication());
        List<List<Object>> overrideRows = new ArrayList<>(m.overrides().stream().map(o -> row(o.prescriptionCode(),
                o.doctorId(), o.doctorName(), o.severity(), o.justification(), o.prescribedAt())).toList());
        if (m.overrideCount() > m.overrides().size()) {
            overrideRows.add(0, row("LƯU Ý CẮT NGẮN", "", "", "",
                    "Chi tiết chỉ hiển thị " + m.overrides().size() + " / " + m.overrideCount()
                            + " lần ghi đè gần nhất (giới hạn " + ReportConstants.MAX_CASE_LIST + " dòng).", ""));
        }
        List<List<Object>> missingRows = new ArrayList<>(m.missingChecks().stream().map(c -> row(c.prescriptionCode(),
                c.doctorId(), c.doctorName(), c.prescribedAt())).toList());
        if (m.missingCheckCount() > m.missingChecks().size()) {
            missingRows.add(0, row("LƯU Ý CẮT NGẮN", "",
                    "Chi tiết chỉ hiển thị " + m.missingChecks().size() + " / " + m.missingCheckCount()
                            + " đơn thiếu kiểm tra gần nhất (giới hạn " + ReportConstants.MAX_CASE_LIST + " dòng).", ""));
        }
        return List.of(
                ReportDocument.Section.of("Tổng quan", METRIC_HEADERS, List.of(
                        row("Đơn thuốc đã khoá", m.lockedPrescriptions()),
                        row("Đơn đã kiểm tra an toàn", m.checkedPrescriptions()),
                        row("Đơn thiếu kết quả kiểm tra (cần rà soát)", m.missingCheckCount()),
                        row("Kết quả kiểm tra không đọc được", m.unreadableChecks()),
                        row("Cảnh báo nghiêm trọng", m.warnings().severe()),
                        row("Cảnh báo trung bình", m.warnings().moderate()),
                        row("Cảnh báo nhẹ", m.warnings().mild()),
                        row("Cặp thuốc chưa xác minh được tương tác", m.unverifiedInteractions()),
                        row("Số lần ghi đè cảnh báo", m.overrideCount()),
                        row("Ghi đè thiếu lý do lâm sàng", m.overridesWithoutReason()),
                        row("Đơn khoá còn nghiêm trọng chưa xử lý (phải bằng 0)", m.unresolvedSevere()))),
                ReportDocument.Section.of("Ghi đè cảnh báo", List.of("Mã đơn", "Mã bác sĩ", "Bác sĩ", "Mức độ",
                                "Lý do lâm sàng", "Ngày kê"),
                        overrideRows),
                ReportDocument.Section.of("Cặp thuốc tương tác thường gặp",
                        List.of("Hoạt chất A", "Hoạt chất B", "Mức độ", "Số lần"),
                        m.topPairs().stream().map(p -> row(p.ingredientA(), p.ingredientB(), p.severity(),
                                p.count())).toList()),
                ReportDocument.Section.of("Tuân thủ theo bác sĩ", List.of("Mã bác sĩ", "Bác sĩ", "Đơn đã khoá",
                                "Đã kiểm tra", "Thiếu kiểm tra", "Ghi đè", "Ghi đè thiếu lý do", "Tuân thủ (%)"),
                        m.doctors().stream().map(d -> row(d.doctorId(), d.doctorName(), d.lockedPrescriptions(),
                                d.checkedPrescriptions(), d.missingCheckCount(), d.overrideCount(),
                                d.overridesWithoutReason(), d.complianceRate())).toList()),
                ReportDocument.Section.of("Đơn khoá thiếu kết quả kiểm tra an toàn",
                        List.of("Mã đơn", "Mã bác sĩ", "Bác sĩ", "Ngày kê"),
                        missingRows));
    }

    // ------------------------------------------------------------------ 05

    private List<ReportDocument.Section> auditLogs(ExportReportRequest r) {
        var filter = new AuditLogReportService.Filter(require(r.from()), require(r.to()), r.actor(), r.actionType(),
                r.dataEntity(), r.targetId(), r.outcome());
        return List.of(new ReportDocument.Section("Nhật ký kiểm toán",
                List.of("Thời điểm", "Mã bản ghi", "Tài khoản", "Mã nhân viên", "Hành động", "Đối tượng", "Mã đối tượng",
                        "Kết quả"),
                () -> new PagedRows<AuditLogItem>(page -> auditLogs.search(filter,
                        PageRequest.of(page, ReportConstants.EXPORT_PAGE_SIZE)), i -> row(i.timestamp(), i.logId(),
                        i.actorUsername(), i.actorStaffId(), i.actionType(), i.dataEntity(), i.targetId(),
                        i.outcome()))));
    }

    // ------------------------------------------------------------------ helpers

    /** The filters the caller sent, as printed on the file. */
    private static List<String> filterLines(ExportReportRequest r) {
        List<String> lines = new ArrayList<>();
        add(lines, "Từ ngày", r.from());
        add(lines, "Đến ngày", r.to());
        add(lines, "Chế độ tổng hợp", r.mode());
        add(lines, "Khoa", r.department());
        add(lines, "Giới tính", r.gender());
        add(lines, "Nhóm tuổi", r.ageGroup());
        add(lines, "Số bệnh hiển thị", r.top());
        add(lines, "Mã bệnh nhân", r.patientId());
        add(lines, "Chỉ số sinh tồn", r.parameters());
        add(lines, "Độ phân giải", r.resolution());
        add(lines, "Mức độ", r.severity());
        add(lines, "Bác sĩ", r.doctorId());
        add(lines, "Thuốc / hoạt chất", r.medication());
        add(lines, "Người thực hiện", r.actor());
        add(lines, "Loại hành động", r.actionType());
        add(lines, "Đối tượng dữ liệu", r.dataEntity());
        add(lines, "Mã đối tượng", r.targetId());
        add(lines, "Kết quả", r.outcome());
        return lines;
    }

    private static void add(List<String> lines, String label, Object value) {
        if (value != null && !(value instanceof List<?> list && list.isEmpty())) {
            lines.add(label + ": " + value);
        }
    }

    private static <T> T require(T value) {
        if (value == null) {
            throw new AppException(ReportErrorCode.INVALID_FILTER);
        }
        return value;
    }

    private static List<Object> row(Object... cells) {
        return java.util.Arrays.asList(cells);
    }

    /** Rows read one page at a time, so the whole result never sits in memory. */
    private static final class PagedRows<T> implements Iterator<List<Object>> {
        private final IntFunction<Page<T>> pages;
        private final java.util.function.Function<T, List<Object>> toRow;
        private Iterator<T> current = java.util.Collections.emptyIterator();
        private int next;
        private boolean last;

        PagedRows(IntFunction<Page<T>> pages, java.util.function.Function<T, List<Object>> toRow) {
            this.pages = pages;
            this.toRow = toRow;
        }

        @Override
        public boolean hasNext() {
            while (!current.hasNext() && !last) {
                Page<T> page = pages.apply(next++);
                current = page.getContent().iterator();
                last = !page.hasNext();
            }
            return current.hasNext();
        }

        @Override
        public List<Object> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return toRow.apply(current.next());
        }
    }
}
