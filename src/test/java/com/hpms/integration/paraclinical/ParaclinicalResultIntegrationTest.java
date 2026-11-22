package com.hpms.integration.paraclinical;

import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-CLS-03 end to end: result entry, the atomic closure of the order, the hand-back to the doctor's sign-off
 * (issue 18) and the real-time notice.
 */
class ParaclinicalResultIntegrationTest extends AbstractParaclinicalIntegrationTest {

    private static final String RESULT = "RBC 4.5 T/L (4.0-5.8); WBC 8.2 G/L (4.0-10.0); HGB 145 g/L (130-170)";
    private static final String CONCLUSION = "Các chỉ số huyết học trong giới hạn tham chiếu";

    /** An order of {@code serviceCodes} whose lines the technician has all taken. */
    private record Work(Staff doctor, Staff technician, String encounterId, String orderId, List<String> lines) {
    }

    private Work startedWork(String... serviceCodes) throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newReadyEncounter(doctor);
        String orderId = orderOf(doctor, encounterId, serviceCodes);
        List<String> lines = detailIds(orderId);
        for (String line : lines) {
            accept(technician, line).andExpect(status().isOk());
        }
        return new Work(doctor, technician, encounterId, orderId, lines);
    }

    // ------------------------------------------------------------------
    // Saving a result
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Saving a result should complete the line, stamp the time and keep the order open while other lines wait")
    void saveCompletesTheLine() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);

        saveResult(work.technician(), work.lines().get(0), RESULT, null)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderStatus").value("PROCESSING"))
                .andExpect(jsonPath("$.data.detail.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.detail.quantitativeResult").value(RESULT))
                .andExpect(jsonPath("$.data.detail.completedTime").isNotEmpty());

        assertThat(orderRepository.findById(work.orderId()).orElseThrow().getOverallStatus()).isEqualTo("PROCESSING");
        assertThat(encounterRepository.findById(work.encounterId()).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        assertThat(audits("UPDATE", work.lines().get(0))).hasSize(2).allSatisfy(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            // states only: the result is clinical text and must not be copied into the audit trail
            assertThat(entry.getChangeDiff()).doesNotContain("RBC").doesNotContain(RESULT);
        });
    }

    @Test
    @DisplayName("A conclusion alone, or a quantitative result alone, should be enough")
    void oneOfTheTwoIsEnough() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);

        saveResult(work.technician(), work.lines().get(0), "  Glucose 5.4 mmol/L  ", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detail.quantitativeResult").value("Glucose 5.4 mmol/L"))
                .andExpect(jsonPath("$.data.detail.qualitativeConclusion").doesNotExist());
        saveResult(work.technician(), work.lines().get(1), null, CONCLUSION).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detail.qualitativeConclusion").value(CONCLUSION));
    }

    @Test
    @DisplayName("The last result should complete the order but leave the encounter waiting until the doctor reads it")
    void lastResultClosesTheOrder() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);
        saveResult(work.technician(), work.lines().get(0), RESULT, null).andExpect(status().isOk());

        saveResult(work.technician(), work.lines().get(1), null, CONCLUSION)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));

        assertThat(orderRepository.findById(work.orderId()).orElseThrow().getOverallStatus()).isEqualTo("COMPLETED");
        assertThat(encounterRepository.findById(work.encounterId()).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        assertThat(orderRepository.findById(work.orderId()).orElseThrow().getAcknowledgedAt()).isNull();

        acknowledge(work.doctor(), work.encounterId(), work.orderId()).andExpect(status().isOk());
        assertThat(encounterRepository.findById(work.encounterId()).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(audits("UPDATE", work.orderId())).singleElement()
                .satisfies(entry -> assertThat(entry.getChangeDiff()).contains("encounterStatus", "AWAITING_LAB", "IN_PROGRESS"));
    }

    @Test
    @DisplayName("Nothing to save should be refused with 422 and leave the line in progress")
    void emptyResultIsRefused() throws Exception {
        Work work = startedWork(LAB_CBC);
        String line = work.lines().get(0);

        saveResult(work.technician(), line, null, null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("CLS_009"));
        saveResult(work.technician(), line, "   ", "\t\n")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message")
                        .value("Phải nhập ít nhất một kết quả định lượng hoặc kết luận mô tả trước khi lưu"));

        assertThat(detailRepository.findById(line).orElseThrow().getDetailStatus()).isEqualTo("PROCESSING");
        assertThat(audits("UPDATE", line)).hasSize(1);
    }

    @Test
    @DisplayName("A result of 2000 characters should be saved and one of 2001 refused with 400")
    void resultLength() throws Exception {
        Work work = startedWork(LAB_CBC, LAB_GLUCOSE);

        saveResult(work.technician(), work.lines().get(0), "x".repeat(2001), null).andExpect(status().isBadRequest());
        saveResult(work.technician(), work.lines().get(0), null, "y".repeat(2001)).andExpect(status().isBadRequest());
        saveResult(work.technician(), work.lines().get(0), "x".repeat(2000), null).andExpect(status().isOk());

        assertThat(detailRepository.findById(work.lines().get(0)).orElseThrow().getQuantitativeResult()).hasSize(2000);
    }

    @Test
    @DisplayName("A line that is already completed should refuse a second save with 409 and keep the first result")
    void resultCannotBeOverwritten() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);
        String line = work.lines().get(0);
        saveResult(work.technician(), line, RESULT, null).andExpect(status().isOk());

        saveResult(work.technician(), line, "Kết quả khác", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));

        assertThat(detailRepository.findById(line).orElseThrow().getQuantitativeResult()).isEqualTo(RESULT);
    }

    // ------------------------------------------------------------------
    // Who may save
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A doctor trying to change a result should be refused with 403 and the specific message")
    void doctorCannotEditResults() throws Exception {
        Work work = startedWork(LAB_CBC);
        String line = work.lines().get(0);

        saveResult(work.doctor(), line, "Doctor's own value", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLS_010"))
                .andExpect(jsonPath("$.message").value("Bác sĩ không được phép sửa kết quả do Kỹ thuật viên nhập"));
        // the same holds once the result is in: no route lets a doctor rewrite it
        saveResult(work.technician(), line, RESULT, null).andExpect(status().isOk());
        saveResult(work.doctor(), line, "Doctor's own value", null).andExpect(status().isForbidden());

        assertThat(detailRepository.findById(line).orElseThrow().getQuantitativeResult()).isEqualTo(RESULT);
        assertThat(audits("UPDATE", line)).anySatisfy(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("FAILURE");
            assertThat(entry.getChangeDiff()).contains("DOCTOR_CANNOT_EDIT");
        });
    }

    @Test
    @DisplayName("Another role, another technician or a line not yet taken should be refused")
    void otherCallersAreRefused() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff owner = technician();
        String orderId = orderOf(doctor, newReadyEncounter(doctor), LAB_CBC, LAB_GLUCOSE);
        String taken = detailIds(orderId).get(0);
        String waiting = detailIds(orderId).get(1);
        accept(owner, taken).andExpect(status().isOk());

        saveResult(staff("NURSE"), taken, RESULT, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_021"));
        saveResult(technician(), taken, RESULT, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_011"));
        saveResult(owner, waiting, RESULT, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));
        saveResult(owner, "CTCLS-26-9999", RESULT, null)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLS_005"));

        assertThat(detailRepository.findById(taken).orElseThrow().getDetailStatus()).isEqualTo("PROCESSING");
        assertThat(detailRepository.findById(waiting).orElseThrow().getDetailStatus()).isEqualTo("PENDING");
    }

    // ------------------------------------------------------------------
    // Hand-back to the doctor
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The doctor cannot sign off while results are missing or unread, and can once the doctor has read them")
    void signOffFollowsTheResults() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);

        signOff(work.doctor(), work.encounterId(), "Theo dõi tại nhà").andExpect(status().isConflict());
        saveResult(work.technician(), work.lines().get(0), RESULT, null).andExpect(status().isOk());
        signOff(work.doctor(), work.encounterId(), "Theo dõi tại nhà").andExpect(status().isConflict());

        saveResult(work.technician(), work.lines().get(1), null, CONCLUSION).andExpect(status().isOk());
        // all results are in, but the encounter still waits for the doctor to read them
        signOff(work.doctor(), work.encounterId(), "Theo dõi tại nhà").andExpect(status().isConflict());

        acknowledge(work.doctor(), work.encounterId(), work.orderId()).andExpect(status().isOk());
        signOff(work.doctor(), work.encounterId(), "Theo dõi tại nhà")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        assertThat(encounterRepository.findById(work.encounterId()).orElseThrow().getIsLocked()).isTrue();
    }

    @Test
    @DisplayName("The examining doctor should read every result, the technician and the files; another doctor may not")
    void doctorReadsTheResults() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);
        inTransaction(() -> {
            String id = UUID.randomUUID().toString();
            entityManager.persist(MediaAttachment.builder().attachmentId("att_" + id)
                    .orderDetail(entityManager.getReference(ParaclinicalOrderDetail.class, work.lines().get(1)))
                    .originalFileName("xquang.pdf").storedFileName(id + ".pdf").filePath("test/old/" + id + ".pdf")
                    .mimeType("application/pdf").fileSizeBytes(2048L).build());
            return null;
        });
        saveResult(work.technician(), work.lines().get(0), RESULT, null).andExpect(status().isOk());
        saveResult(work.technician(), work.lines().get(1), null, CONCLUSION).andExpect(status().isOk());

        readOrders(work.doctor(), work.encounterId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[0].details[0].quantitativeResult").value(RESULT))
                .andExpect(jsonPath("$.data[0].details[0].technicianId").value(work.technician().staffId()))
                .andExpect(jsonPath("$.data[0].details[1].qualitativeConclusion").value(CONCLUSION))
                .andExpect(jsonPath("$.data[0].details[1].attachments.length()").value(1))
                .andExpect(jsonPath("$.data[0].details[1].attachments[0].fileName").value("xquang.pdf"));
        readOrders(doctor(), work.encounterId()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Two technicians saving the last two results at the same moment should close the order exactly once")
    void simultaneousLastResults() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newReadyEncounter(doctor);
        String orderId = orderOf(doctor, encounterId, LAB_CBC, IMG_XRAY);
        List<String> lines = detailIds(orderId);
        Staff lab = technician();
        Staff imaging = technician();
        accept(lab, lines.get(0)).andExpect(status().isOk());
        accept(imaging, lines.get(1)).andExpect(status().isOk());

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> labSaves = () -> {
                go.await();
                return saveResult(lab, lines.get(0), RESULT, null).andReturn().getResponse().getStatus();
            };
            Callable<Integer> imagingSaves = () -> {
                go.await();
                return saveResult(imaging, lines.get(1), null, CONCLUSION).andReturn().getResponse().getStatus();
            };
            Future<Integer> first = pool.submit(labSaves);
            Future<Integer> second = pool.submit(imagingSaves);
            go.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(orderRepository.findById(orderId).orElseThrow().getOverallStatus()).isEqualTo("COMPLETED");
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        long closures = lines.stream().flatMap(line -> audits("UPDATE", line).stream())
                // the audit column is jsonb: keys come back in its own order, so match the value, not the whole text
                .filter(entry -> entry.getChangeDiff().contains("\"orderStatus\": {\"to\": \"COMPLETED\""))
                .count();
        assertThat(closures).as("the order closes once").isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // Real-time notice
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The ordering doctor should be told when the last result is in, and no one else")
    void orderingDoctorIsNotified() throws Exception {
        Work work = startedWork(LAB_CBC, IMG_XRAY);
        Staff bystander = doctor();
        MvcResult ordering = openStream(work.doctor());
        MvcResult other = openStream(bystander);

        saveResult(work.technician(), work.lines().get(0), RESULT, null).andExpect(status().isOk());
        assertThat(ordering.getResponse().getContentAsString()).doesNotContain(work.orderId());

        saveResult(work.technician(), work.lines().get(1), null, CONCLUSION).andExpect(status().isOk());

        String received = ordering.getResponse().getContentAsString();
        assertThat(received).contains("event:paraclinical-order-completed").contains(work.orderId())
                .contains(work.encounterId())
                // only identifiers travel in the event, never a result
                .doesNotContain(CONCLUSION).doesNotContain("RBC");
        assertThat(other.getResponse().getContentAsString()).doesNotContain(work.orderId());
    }

    @Test
    @DisplayName("A result that is refused should notify no one")
    void refusedResultNotifiesNoOne() throws Exception {
        Work work = startedWork(LAB_CBC);
        MvcResult ordering = openStream(work.doctor());

        saveResult(work.technician(), work.lines().get(0), null, null).andExpect(status().isUnprocessableEntity());
        saveResult(technician(), work.lines().get(0), RESULT, null).andExpect(status().isForbidden());

        assertThat(ordering.getResponse().getContentAsString()).doesNotContain("paraclinical-order-completed");
    }

    @Test
    @DisplayName("Only doctors may open the event stream")
    void eventStreamIsForDoctors() throws Exception {
        mockMvc.perform(get("/api/v1/paraclinical/events").header("Authorization", "Bearer " + technician().token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/events")).andExpect(status().isUnauthorized());
    }

    private MvcResult openStream(Staff doctor) throws Exception {
        return mockMvc.perform(get("/api/v1/paraclinical/events").header("Authorization", "Bearer " + doctor.token()))
                .andExpect(request().asyncStarted())
                .andReturn();
    }

    @Test
    @DisplayName("Saving the same result again should answer 200 with the replay header and not close the order or notify twice")
    void sameResultRetryIsReplayed() throws Exception {
        Work work = startedWork(LAB_CBC);
        String line = work.lines().get(0);
        MvcResult stream = openStream(work.doctor());
        saveResult(work.technician(), line, RESULT, CONCLUSION)
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Idempotent-Replayed"));
        assertThat(countEvents(stream, work.orderId())).isEqualTo(1);

        saveResult(work.technician(), line, "  " + RESULT + "  ", CONCLUSION)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.data.detail.quantitativeResult").value(RESULT));

        assertThat(countEvents(stream, work.orderId())).as("the doctor is told once").isEqualTo(1);
        assertThat(audits("UPDATE", line)).as("a replay writes no audit entry").hasSize(2);
        assertThat(encounterRepository.findById(work.encounterId()).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
    }

    @Test
    @DisplayName("A different result for a completed line, or the same one from another caller, is not a replay")
    void differentResultIsNotAReplay() throws Exception {
        Work work = startedWork(LAB_CBC);
        String line = work.lines().get(0);
        saveResult(work.technician(), line, RESULT, null).andExpect(status().isOk());

        saveResult(work.technician(), line, RESULT + " (sửa)", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));
        saveResult(work.technician(), line, null, CONCLUSION)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));
        // another technician is told the line is finished (the guard checks the state before who took the line)
        saveResult(technician(), line, RESULT, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_008"));
        saveResult(work.doctor(), line, RESULT, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLS_010"));

        assertThat(detailRepository.findById(line).orElseThrow().getQuantitativeResult()).isEqualTo(RESULT);
        assertThat(detailRepository.findById(line).orElseThrow().getQualitativeConclusion()).isNull();
    }

    @Test
    @DisplayName("Two identical saves at the same moment should leave one result, one closure and one notice")
    void simultaneousIdenticalSaves() throws Exception {
        Work work = startedWork(LAB_CBC);
        String line = work.lines().get(0);
        MvcResult stream = openStream(work.doctor());

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> save = () -> {
                go.await();
                return saveResult(work.technician(), line, RESULT, null).andReturn().getResponse().getStatus();
            };
            Future<Integer> first = pool.submit(save);
            Future<Integer> second = pool.submit(save);
            go.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(countEvents(stream, work.orderId())).isEqualTo(1);
        assertThat(audits("UPDATE", line)).hasSize(2);
    }

    private static int countEvents(MvcResult stream, String orderId) throws Exception {
        String content = stream.getResponse().getContentAsString();
        int count = 0;
        for (int at = content.indexOf("event:paraclinical-order-completed"); at >= 0;
             at = content.indexOf("event:paraclinical-order-completed", at + 1)) {
            count++;
        }
        return content.contains(orderId) ? count : 0;
    }
}
