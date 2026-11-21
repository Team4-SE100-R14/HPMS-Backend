package com.hpms.integration.paraclinical;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The code against the state machine diagrams of {@code HPMS-7. State Machine Diagram.svg}: diagram 3 (PhieuKham, the
 * part that concerns paraclinical work) and diagram 5 (PhieuChiDinhCLS). Each test walks the edges of a diagram with
 * the real endpoints and then tries the transitions the diagram does not have.
 *
 * <pre>
 * Diagram 5 (order):  [start] -- Bác sĩ tạo chỉ định CLS --> ChoThucHien (PENDING)
 *                     ChoThucHien -- Tiếp nhận & Bắt đầu thực hiện --> DangThucHien (PROCESSING)
 *                     DangThucHien -- Nhập & Duyệt kết quả CLS --> DaCoKetQua (COMPLETED) -- [end]
 * Diagram 3 (encounter):  DangKham (IN_PROGRESS) -- Chỉ định cận lâm sàng --> ChoKetQuaCLS (AWAITING_LAB)
 *                         ChoKetQuaCLS -- Có kết quả CLS & Bác sĩ đọc kết quả --> DangKham
 *                         DangKham -- Hoàn tất khám --> HoanTat (COMPLETED)
 *                         note: DangKham <-> ChoKetQuaCLS as many times as more tests come up
 * </pre>
 */
class ParaclinicalStateMachineIntegrationTest extends AbstractParaclinicalIntegrationTest {

    private String encounterStatus(String encounterId) {
        return encounterRepository.findById(encounterId).orElseThrow().getStatus();
    }

    private String orderStatus(String orderId) {
        return orderRepository.findById(orderId).orElseThrow().getOverallStatus();
    }

    private String lineStatus(String detailId) {
        return detailRepository.findById(detailId).orElseThrow().getDetailStatus();
    }

    @Test
    @DisplayName("Diagram 5: an order goes ChoThucHien -> DangThucHien -> DaCoKetQua, derived from its lines, with no other path")
    void orderLifecycle() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newReadyEncounter(doctor);

        // start -> ChoThucHien
        String orderId = orderOf(doctor, encounterId, LAB_CBC, IMG_XRAY);
        List<String> lines = detailIds(orderId);
        assertThat(orderStatus(orderId)).isEqualTo("PENDING");
        assertThat(lines).allSatisfy(line -> assertThat(lineStatus(line)).isEqualTo("PENDING"));

        // ChoThucHien -> DangThucHien at the first intake; the other line keeps waiting
        accept(technician, lines.get(0)).andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("PROCESSING");
        assertThat(lineStatus(lines.get(1))).isEqualTo("PENDING");

        // still DangThucHien while any line is unfinished, even when the other line has not started
        accept(technician, lines.get(1)).andExpect(status().isOk());
        saveResult(technician, lines.get(0), "HGB 145 g/L", null).andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("PROCESSING");
        assertThat(lineStatus(lines.get(0))).isEqualTo("COMPLETED");

        // DangThucHien -> DaCoKetQua with the last result, atomically
        saveResult(technician, lines.get(1), null, "Không thấy tổn thương").andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("COMPLETED");
        assertThat(lines).allSatisfy(line -> assertThat(lineStatus(line)).isEqualTo("COMPLETED"));

        // DaCoKetQua is final: nothing moves it, a line or the order, not even the doctor reading it
        acknowledge(doctor, encounterId, orderId).andExpect(status().isOk());
        saveResult(technician, lines.get(0), "Kết quả khác", null).andExpect(status().isConflict());
        assertThat(orderStatus(orderId)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Diagram 5: the transitions the diagram does not have are refused: no skipping, no going back, no cancelling")
    void orderTransitionsNotInTheDiagram() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String orderId = orderOf(doctor, newReadyEncounter(doctor), LAB_CBC);
        String line = detailIds(orderId).get(0);

        // ChoThucHien -> DaCoKetQua without DangThucHien: a result needs the line to be taken first
        saveResult(technician, line, "HGB 145 g/L", null).andExpect(status().isConflict());
        assertThat(lineStatus(line)).isEqualTo("PENDING");
        assertThat(orderStatus(orderId)).isEqualTo("PENDING");

        accept(technician, line).andExpect(status().isOk());
        // taking it again by someone else (a second DangThucHien) and any way back to ChoThucHien
        accept(technician(), line).andExpect(status().isConflict());
        assertThat(lineStatus(line)).isEqualTo("PROCESSING");

        saveResult(technician, line, "HGB 145 g/L", null).andExpect(status().isOk());
        // a finished line cannot be re-opened, re-assigned or rewritten
        accept(technician(), line).andExpect(status().isConflict());
        saveResult(technician, line, "Kết quả khác", null).andExpect(status().isConflict());
        assertThat(lineStatus(line)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Diagram 3: ChoKetQuaCLS goes back to DangKham only when the results are in AND the doctor has read them")
    void encounterReturnsOnlyWhenTheDoctorReadsTheResults() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newReadyEncounter(doctor);
        assertThat(encounterStatus(encounterId)).isEqualTo("IN_PROGRESS");

        // DangKham -> ChoKetQuaCLS on "Chỉ định cận lâm sàng"
        String orderId = orderOf(doctor, encounterId, LAB_CBC, IMG_XRAY);
        assertThat(encounterStatus(encounterId)).isEqualTo("AWAITING_LAB");
        List<String> lines = detailIds(orderId);

        // "Bác sĩ đọc kết quả" before there are results is refused
        acknowledge(doctor, encounterId, orderId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_023"));
        accept(technician, lines.get(0)).andExpect(status().isOk());
        accept(technician, lines.get(1)).andExpect(status().isOk());
        saveResult(technician, lines.get(0), "HGB 145 g/L", null).andExpect(status().isOk());
        acknowledge(doctor, encounterId, orderId).andExpect(status().isConflict());
        assertThat(encounterStatus(encounterId)).as("results are still missing").isEqualTo("AWAITING_LAB");

        // "Có kết quả CLS" alone is not enough either: the encounter keeps waiting until the doctor reads
        saveResult(technician, lines.get(1), null, "Không thấy tổn thương").andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("COMPLETED");
        assertThat(encounterStatus(encounterId)).as("results are in, not read yet").isEqualTo("AWAITING_LAB");
        signOff(doctor, encounterId, "Theo dõi tại nhà").andExpect(status().isConflict());

        // ... & "Bác sĩ đọc kết quả": ChoKetQuaCLS -> DangKham
        acknowledge(doctor, encounterId, orderId).andExpect(status().isOk());
        assertThat(encounterStatus(encounterId)).isEqualTo("IN_PROGRESS");

        // DangKham -> HoanTat
        signOff(doctor, encounterId, "Theo dõi tại nhà").andExpect(status().isOk());
        assertThat(encounterStatus(encounterId)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Diagram 3 note: DangKham <-> ChoKetQuaCLS as many times as more tests come up, one order at a time")
    void severalCyclesAsTheNoteSays() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newReadyEncounter(doctor);

        List<String> orders = new java.util.ArrayList<>();
        String[][] requested = {{LAB_CBC}, {IMG_XRAY}, {LAB_GLUCOSE, IMG_ULTRASOUND}};
        for (String[] services : requested) {
            assertThat(encounterStatus(encounterId)).isEqualTo("IN_PROGRESS");
            String orderId = orderOf(doctor, encounterId, services);
            orders.add(orderId);
            assertThat(encounterStatus(encounterId)).isEqualTo("AWAITING_LAB");

            // while this order is open no second one is accepted
            placeOrder(doctor, encounterId, "Cần thêm xét nghiệm", LAB_GLUCOSE, LAB_CBC).andExpect(status().isConflict());

            for (String line : detailIds(orderId)) {
                accept(technician, line).andExpect(status().isOk());
                saveResult(technician, line, "Kết quả " + line, null).andExpect(status().isOk());
            }
            assertThat(encounterStatus(encounterId)).isEqualTo("AWAITING_LAB");
            acknowledge(doctor, encounterId, orderId).andExpect(status().isOk());
        }

        assertThat(encounterStatus(encounterId)).isEqualTo("IN_PROGRESS");
        assertThat(orders).doesNotHaveDuplicates();
        // every cycle kept its own order and results
        readOrders(doctor, encounterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].orderId").value(orders.get(0)))
                .andExpect(jsonPath("$.data[2].orderId").value(orders.get(2)))
                .andExpect(jsonPath("$.data[2].details.length()").value(2))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[1].acknowledgedAt").isNotEmpty());

        // after the last cycle the doctor finishes the examination
        signOff(doctor, encounterId, "Theo dõi tại nhà").andExpect(status().isOk());
        assertThat(encounterStatus(encounterId)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Diagram 3: an order can be placed only from DangKham, never from DangCho, HoanTat or while ChoKetQuaCLS")
    void orderOnlyFromDangKham() throws Exception {
        seedCatalog();
        Staff doctor = doctor();

        for (String state : List.of("WAITING", "COMPLETED")) {
            String encounterId = newEncounter(doctor, state);
            placeOrder(doctor, encounterId, "Nghi ngờ viêm phổi", LAB_CBC).andExpect(status().isConflict());
            assertThat(encounterStatus(encounterId)).isEqualTo(state);
        }

        // ChoKetQuaCLS: the open order keeps the encounter waiting, another request is refused
        String awaiting = newEncounter(doctor, "IN_PROGRESS");
        orderOf(doctor, awaiting, LAB_CBC);
        placeOrder(doctor, awaiting, "Chẩn đoán khác", IMG_XRAY).andExpect(status().isConflict());
        assertThat(encounterStatus(awaiting)).isEqualTo("AWAITING_LAB");
        assertThat(orderRepository.count()).isEqualTo(1);
    }
}
