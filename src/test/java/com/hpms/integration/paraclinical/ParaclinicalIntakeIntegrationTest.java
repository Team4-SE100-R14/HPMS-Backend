package com.hpms.integration.paraclinical;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-CLS-02 end to end: the technician worklist and intake of a service line, with the order status following.
 */
class ParaclinicalIntakeIntegrationTest extends AbstractParaclinicalIntegrationTest {

    // ------------------------------------------------------------------
    // Intake
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A technician taking a line should make it in progress with their name and start time, and its order too")
    void acceptTakesTheLine() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC, IMG_XRAY);
        String first = detailIds(orderId).get(0);

        accept(technician, first)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value(orderId))
                .andExpect(jsonPath("$.data.orderStatus").value("PROCESSING"))
                .andExpect(jsonPath("$.data.detail.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.detail.technicianId").value(technician.staffId()))
                .andExpect(jsonPath("$.data.detail.startedTime").isNotEmpty());

        assertThat(orderRepository.findById(orderId).orElseThrow().getOverallStatus()).isEqualTo("PROCESSING");
        // the second line is untouched and the encounter keeps waiting for the results
        assertThat(detailRepository.findById(detailIds(orderId).get(1)).orElseThrow().getDetailStatus())
                .isEqualTo("PENDING");
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");

        assertThat(audits("UPDATE", first)).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("PENDING", "PROCESSING", technician.staffId());
        });
    }

    @Test
    @DisplayName("Technicians of different rooms should take different lines of one order without blocking each other")
    void linesAreIndependent() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC, IMG_XRAY);
        List<String> lines = detailIds(orderId);
        Staff lab = technician();
        Staff imaging = technician();

        accept(lab, lines.get(0)).andExpect(status().isOk());
        accept(imaging, lines.get(1)).andExpect(status().isOk()).andExpect(jsonPath("$.data.orderStatus").value("PROCESSING"));

        assertThat(detailRepository.findById(lines.get(0)).orElseThrow().getTechnician().getStaffId())
                .isEqualTo(lab.staffId());
        assertThat(detailRepository.findById(lines.get(1)).orElseThrow().getTechnician().getStaffId())
                .isEqualTo(imaging.staffId());
    }

    @Test
    @DisplayName("Taking a line that is already taken should be refused with 409 and leave the first technician in place")
    void acceptTwiceIsRefused() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC);
        String line = detailIds(orderId).get(0);
        Staff first = technician();
        accept(first, line).andExpect(status().isOk());

        accept(technician(), line)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_007"));

        assertThat(detailRepository.findById(line).orElseThrow().getTechnician().getStaffId())
                .isEqualTo(first.staffId());
        assertThat(audits("UPDATE", line)).extracting(entry -> entry.getOutcome())
                .containsExactlyInAnyOrder("SUCCESS", "FAILURE");
    }

    @Test
    @DisplayName("Two technicians taking the same line at the same moment should leave exactly one winner")
    void simultaneousIntake() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC);
        String line = detailIds(orderId).get(0);
        Staff one = technician();
        Staff two = technician();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> takeAsOne = () -> accept(one, line).andReturn().getResponse().getStatus();
            Callable<Integer> takeAsTwo = () -> accept(two, line).andReturn().getResponse().getStatus();
            Future<Integer> first = pool.submit(takeAsOne);
            Future<Integer> second = pool.submit(takeAsTwo);
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("A doctor, a nurse or a receptionist taking a line should be refused with 403 and the specific message")
    void onlyTechniciansMayTakeALine() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC);
        String line = detailIds(orderId).get(0);

        accept(doctor, line)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLS_006"))
                .andExpect(jsonPath("$.message").value("Chỉ Kỹ thuật viên CLS mới có quyền tiếp nhận dịch vụ"));
        accept(staff("NURSE"), line).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_006"));
        accept(staff("RECEPTIONIST"), line).andExpect(status().isForbidden());

        assertThat(detailRepository.findById(line).orElseThrow().getDetailStatus()).isEqualTo("PENDING");
        assertThat(audits("UPDATE", line)).hasSize(3)
                .allSatisfy(entry -> assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    @Test
    @DisplayName("Taking an unknown line should be answered with 404")
    void unknownLine() throws Exception {
        accept(technician(), "CTCLS-26-9999")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLS_005"));
    }

    // ------------------------------------------------------------------
    // Worklist
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The worklist should show waiting and in-progress lines with patient, diagnosis and doctor, oldest order first")
    void worklistShowsOpenWork() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String older = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC);
        String newer = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), IMG_XRAY, LAB_GLUCOSE);
        Staff technician = technician();
        accept(technician, detailIds(older).get(0)).andExpect(status().isOk());

        worklist(technician, "")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.pagination.totalElements").value(3))
                .andExpect(jsonPath("$.data[0].orderId").value(older))
                .andExpect(jsonPath("$.data[0].status").value("PROCESSING"))
                .andExpect(jsonPath("$.data[0].technicianId").value(technician.staffId()))
                .andExpect(jsonPath("$.data[0].patientName").value("Test Patient"))
                .andExpect(jsonPath("$.data[0].provisionalDiagnosis").value("Nghi ngờ viêm phổi"))
                .andExpect(jsonPath("$.data[0].orderedByStaffId").value(doctor.staffId()))
                .andExpect(jsonPath("$.data[1].orderId").value(newer));
    }

    @Test
    @DisplayName("The worklist should filter by kind and by status, and page its result")
    void worklistFilters() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC, LAB_GLUCOSE, IMG_XRAY);
        Staff technician = technician();
        accept(technician, detailIds(orderId).get(0)).andExpect(status().isOk());

        worklist(technician, "type=LABORATORY")
                .andExpect(jsonPath("$.pagination.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].serviceType").value("LABORATORY"));
        worklist(technician, "type=IMAGING&status=PENDING")
                .andExpect(jsonPath("$.pagination.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].serviceCode").value(IMG_XRAY));
        worklist(technician, "status=PROCESSING").andExpect(jsonPath("$.pagination.totalElements").value(1));
        worklist(technician, "status=COMPLETED").andExpect(jsonPath("$.pagination.totalElements").value(0));
        worklist(technician, "size=2&page=1")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.pagination.totalPages").value(2))
                .andExpect(jsonPath("$.pagination.hasPrevious").value(true));
    }

    @Test
    @DisplayName("A bad filter or page size should be refused with 400, and the worklist is closed to other roles")
    void worklistInput() throws Exception {
        Staff technician = technician();

        worklist(technician, "type=BLOOD").andExpect(status().isBadRequest());
        worklist(technician, "status=DONE").andExpect(status().isBadRequest());
        worklist(technician, "size=0").andExpect(status().isBadRequest());
        worklist(technician, "size=1000").andExpect(status().isBadRequest());
        worklist(technician, "page=-1").andExpect(status().isBadRequest());

        worklist(doctor(), "").andExpect(status().isForbidden());
        worklist(staff("NURSE"), "").andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("The technician who took a line asking again should get 200 with the replay header and change nothing")
    void sameTechnicianRetryIsReplayed() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC, IMG_XRAY);
        String line = detailIds(orderId).get(0);
        accept(technician, line).andExpect(status().isOk()).andExpect(header().doesNotExist("Idempotent-Replayed"));
        java.time.Instant startedAt = detailRepository.findById(line).orElseThrow().getStartedTime();

        accept(technician, line)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.detail.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.detail.technicianId").value(technician.staffId()));

        assertThat(detailRepository.findById(line).orElseThrow().getStartedTime()).isEqualTo(startedAt);
        assertThat(audits("UPDATE", line)).as("a replay writes no audit entry").hasSize(1);
    }

    @Test
    @DisplayName("A line taken by one technician should still be refused with 409 for another, replay or not")
    void anotherTechnicianIsNotAReplay() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String orderId = orderOf(doctor, newEncounter(doctor, "IN_PROGRESS"), LAB_CBC);
        String line = detailIds(orderId).get(0);
        Staff owner = technician();
        accept(owner, line).andExpect(status().isOk());

        accept(technician(), line).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_007"));
        accept(owner, line).andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));
    }
}
