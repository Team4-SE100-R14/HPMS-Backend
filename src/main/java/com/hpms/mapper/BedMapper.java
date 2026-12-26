package com.hpms.mapper;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse.DepartmentRooms;
import com.hpms.entity.auth.Department;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRoomRow;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.service.inpatient.BedCardStatusPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Turns beds, their patients and their latest vital signs into what the bed board reads. */
public final class BedMapper {

    private static final char BED_CODE_SEPARATOR = '-';

    /** Rooms made of digits come in numeric order (9 before 10), the others after them in alphabetical order. */
    private static final Comparator<String> ROOM_ORDER = Comparator
            .comparing((String room) -> !room.chars().allMatch(Character::isDigit))
            .thenComparing(room -> room.chars().allMatch(Character::isDigit) ? room.length() : 0)
            .thenComparing(Comparator.naturalOrder());

    private BedMapper() {
    }

    /**
     * A bed as a card of the board.
     *
     * @param bed      the bed with its patient
     * @param readings the parameters of the newest valid sheet of the patient, any order; empty without a sheet
     */
    public static BedCardResponse toCard(BedRow bed, List<BedReadingRow> readings) {
        boolean hasPatient = bed.inpatientId() != null;
        List<VitalReading> cardReadings = hasPatient ? toSixReadings(readings) : List.of();
        BedStatus bedStatus = BedStatus.valueOf(bed.bedStatus());
        return new BedCardResponse(
                bed.bedId(),
                labelOf(bed.bedId()),
                bedStatus,
                BedCardStatusPolicy.resolve(bedStatus, hasPatient, cardReadings),
                bed.inpatientId(),
                bed.patientId(),
                bed.patientFullName(),
                hasPatient ? measuredAtOf(readings) : null,
                cardReadings);
    }

    /** A bed with everything the card leaves out. {@code now} is the instant the days in hospital are counted to. */
    public static BedDetailResponse toDetail(BedRow bed, List<BedReadingRow> readings, Instant now) {
        return toDetail(bed, readings, now, null, null, null, null, null);
    }

    /** A bed with everything the card leaves out, including display-masked patient PII (REQ-ADM-05) and BHYT. */
    public static BedDetailResponse toDetail(BedRow bed, List<BedReadingRow> readings, Instant now,
                                             String citizenIdMasked, String phoneNumberMasked,
                                             String healthInsuranceNumber, String emergencyContactName,
                                             String emergencyContactPhoneMasked) {
        BedCardResponse card = toCard(bed, readings);
        boolean hasPatient = bed.inpatientId() != null;
        return new BedDetailResponse(
                card.bedId(),
                card.bedLabel(),
                card.bedStatus(),
                card.cardStatus(),
                bed.roomNumber(),
                bed.departmentCode(),
                bed.departmentName(),
                card.inpatientId(),
                card.patientCode(),
                card.patientName(),
                hasPatient ? new DoctorSummary(bed.attendingDoctorId(), bed.attendingDoctorName()) : null,
                bed.admissionDiagnosis(),
                bed.admittedAt(),
                hasPatient ? Math.max(0L, Duration.between(bed.admittedAt(), now).toDays()) : null,
                bed.occupiedSince(),
                card.measuredAt(),
                card.readings(),
                hasPatient ? citizenIdMasked : null,
                hasPatient ? phoneNumberMasked : null,
                hasPatient ? healthInsuranceNumber : null,
                hasPatient ? emergencyContactName : null,
                hasPatient ? emergencyContactPhoneMasked : null);
    }

    /**
     * The departments with their rooms, in the order of {@code departments}; a department without a bed has no room.
     *
     * @param departments the departments to offer, already ordered
     * @param rooms       the rooms that have a bed, in any order
     */
    public static BedFilterResponse toFilters(List<Department> departments, List<BedRoomRow> rooms) {
        Map<String, List<String>> roomsByDepartment = rooms.stream().collect(Collectors.groupingBy(
                BedRoomRow::departmentCode, Collectors.mapping(BedRoomRow::roomNumber, Collectors.toList())));
        List<DepartmentRooms> offered = departments.stream()
                .map(department -> new DepartmentRooms(department.getDepartmentCode(), department.getDepartmentName(),
                        roomsByDepartment.getOrDefault(department.getDepartmentCode(), List.of()).stream()
                                .sorted(ROOM_ORDER).toList()))
                .toList();
        return new BedFilterResponse(offered);
    }

    /** The readings of the patients, grouped by inpatient, to hand each card its own. */
    public static Map<String, List<BedReadingRow>> groupByInpatient(List<BedReadingRow> readings) {
        return readings.stream().collect(Collectors.groupingBy(BedReadingRow::inpatientId));
    }

    /** The label on the card: the part of the bed code after its last dash, {@code Bed-302A} gives {@code 302A}. */
    static String labelOf(String bedId) {
        int separator = bedId.lastIndexOf(BED_CODE_SEPARATOR);
        return separator < 0 || separator == bedId.length() - 1 ? bedId : bedId.substring(separator + 1);
    }

    /** Always the six parameters in the order of {@link VitalParameter}; one that has no row is missing. */
    private static List<VitalReading> toSixReadings(List<BedReadingRow> readings) {
        Map<String, BedReadingRow> byParameter = readings.stream()
                .collect(Collectors.toMap(BedReadingRow::parameterName, Function.identity(), (first, second) -> first));
        return Arrays.stream(VitalParameter.values())
                .map(parameter -> toReading(parameter, byParameter.get(parameter.name())))
                .toList();
    }

    private static VitalReading toReading(VitalParameter parameter, BedReadingRow row) {
        if (row == null || row.measuredValue() == null) {
            return new VitalReading(parameter.name(), null, VitalLevel.MISSING.name());
        }
        return new VitalReading(parameter.name(), displayValue(parameter, row.measuredValue()), row.thresholdLevel());
    }

    /** Temperature keeps its decimal, the other parameters are whole numbers. */
    private static String displayValue(VitalParameter parameter, BigDecimal value) {
        int scale = parameter == VitalParameter.TEMPERATURE ? 1 : 0;
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    private static Instant measuredAtOf(List<BedReadingRow> readings) {
        return readings.isEmpty() ? null : readings.get(0).measuredAt();
    }
}
