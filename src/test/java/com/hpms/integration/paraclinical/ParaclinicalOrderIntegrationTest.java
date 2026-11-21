package com.hpms.integration.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.ResultActions;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-CLS-01 end to end: real tokens, a real PostgreSQL with the unique order per encounter, real audit rows.
 */
class ParaclinicalOrderIntegrationTest extends AbstractParaclinicalIntegrationTest {

    private static final String DIAGNOSIS = "Nghi ngờ viêm phổi";

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("Ordering should create one order and one pending line per service, and put the encounter in awaiting-lab")
    void orderIsCreated() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, IMG_XRAY)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value(org.hamcrest.Matchers.matchesPattern("CLS-\\d{2}-\\d{4}")))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.provisionalDiagnosis").value(DIAGNOSIS))
                .andExpect(jsonPath("$.data.orderedByStaffId").value(doctor.staffId()))
                .andExpect(jsonPath("$.data.details.length()").value(2))
                .andExpect(jsonPath("$.data.details[0].detailId")
                        .value(org.hamcrest.Matchers.matchesPattern("CTCLS-\\d{2}-\\d{4}")))
                .andExpect(jsonPath("$.data.details[0].serviceCode").value(LAB_CBC))
                .andExpect(jsonPath("$.data.details[0].serviceType").value("LABORATORY"))
                .andExpect(jsonPath("$.data.details[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.details[1].serviceCode").value(IMG_XRAY))
                .andExpect(jsonPath("$.data.details[1].serviceType").value("IMAGING"));

        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        ParaclinicalOrder order = orderRepository.findOpenByEncounterId(encounterId).orElseThrow();
        assertThat(order.getOverallStatus()).isEqualTo("PENDING");

        assertThat(audits("ADD", order.getOrderId())).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains(LAB_CBC, IMG_XRAY).doesNotContain(DIAGNOSIS);
        });
    }

    @Test
    @DisplayName("A service named twice should become one line, and codes are matched ignoring surrounding spaces")
    void repeatedServiceIsOneLine() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, " " + LAB_CBC + " ", LAB_GLUCOSE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.details.length()").value(2));
    }

    @Test
    @DisplayName("A second order while the first one is open should be refused with 409 and leave the first one alone")
    void secondOrderIsRefused() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());

        placeOrder(doctor, encounterId, "Chẩn đoán khác", IMG_XRAY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_002"));

        assertThat(orderRepository.count()).isEqualTo(1);
        assertThat(orderRepository.findOpenByEncounterId(encounterId).orElseThrow().getProvisionalDiagnosis())
                .isEqualTo(DIAGNOSIS);
    }

    @Test
    @DisplayName("Two simultaneous identical orders should produce one order, one answer 201 and one replay, and no wasted number")
    void simultaneousOrders() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> submit = () -> placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC)
                    .andReturn().getResponse().getStatus();
            Future<Integer> first = pool.submit(submit);
            Future<Integer> second = pool.submit(submit);
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(orderRepository.count()).isEqualTo(1);

        // the replay rolled its numbers back: the next order is number 2, its lines continue after the first order's
        Staff other = doctor();
        placeOrder(other, newEncounter(other, "IN_PROGRESS"), DIAGNOSIS, LAB_GLUCOSE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderId").value(org.hamcrest.Matchers.endsWith("-0002")))
                .andExpect(jsonPath("$.data.details[0].detailId").value(org.hamcrest.Matchers.endsWith("-0002")));
    }

    @Test
    @DisplayName("A missing diagnosis, a too short diagnosis or no service should be refused with 400 and the field message")
    void invalidInputIsRefused() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        placeOrder(doctor, encounterId, "   ", LAB_CBC)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Bắt buộc phải nhập chẩn đoán sơ bộ để chỉ định cận lâm sàng"));
        placeOrder(doctor, encounterId, "ab", LAB_CBC).andExpect(status().isBadRequest());
        placeOrder(doctor, encounterId, DIAGNOSIS)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Phải chọn ít nhất một dịch vụ cận lâm sàng"));

        assertThat(orderRepository.count()).isZero();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("An unknown or retired service should refuse the whole order with 422 and change nothing")
    void unknownServiceIsRefused() throws Exception {
        seedCatalog();
        serviceRepository.save(service("T-RETIRED", "Dịch vụ đã ngừng", "LABORATORY", false, false));
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, "T-NOPE")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLS_004"));
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, "T-RETIRED").andExpect(status().isUnprocessableEntity());

        assertThat(orderRepository.count()).isZero();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        // a refused order must not use up a code: the next one is still number 1
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC)
                .andExpect(jsonPath("$.data.details[0].detailId").value(org.hamcrest.Matchers.endsWith("-0001")));
    }

    @Test
    @DisplayName("An encounter that is waiting or already completed should refuse an order with 409")
    void onlyInProgressEncounterAcceptsAnOrder() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String waiting = newEncounter(doctor, "WAITING");
        String completed = newEncounter(doctor, "COMPLETED");

        placeOrder(doctor, waiting, DIAGNOSIS, LAB_CBC)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_003"));
        placeOrder(doctor, completed, DIAGNOSIS, LAB_CBC).andExpect(status().isConflict());

        assertThat(orderRepository.count()).isZero();
        assertThat(audits("ADD", waiting)).singleElement()
                .satisfies(entry -> assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    @Test
    @DisplayName("Only the examining doctor may order; another doctor, a nurse or a technician is refused with 403")
    void onlyTheExaminingDoctorMayOrder() throws Exception {
        seedCatalog();
        Staff examining = doctor();
        String encounterId = newEncounter(examining, "IN_PROGRESS");

        placeOrder(doctor(), encounterId, DIAGNOSIS, LAB_CBC)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLI_004"));
        placeOrder(staff("NURSE"), encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isForbidden());
        placeOrder(technician(), encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isForbidden());

        assertThat(orderRepository.count()).isZero();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("An order for an unknown encounter should be answered with 404")
    void unknownEncounter() throws Exception {
        seedCatalog();
        placeOrder(doctor(), "enc_missing", DIAGNOSIS, LAB_CBC)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLI_001"));
    }

    @Test
    @DisplayName("The examining doctor should read the orders of the encounter and one by id; another doctor gets 403")
    void readingTheOrders() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String noOrder = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC);

        readOrders(doctor, encounterId)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].orderId").value(orderId))
                .andExpect(jsonPath("$.data[0].acknowledgedAt").doesNotExist())
                .andExpect(jsonPath("$.data[0].details[0].serviceName").value("Công thức máu toàn phần (CBC)"));
        readOrder(doctor, encounterId, orderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value(orderId));
        readOrders(doctor(), encounterId).andExpect(status().isForbidden());
        readOrder(doctor(), encounterId, orderId).andExpect(status().isForbidden());

        // an encounter without orders has an empty list; an order is found only through its own encounter
        readOrders(doctor, noOrder).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        readOrder(doctor, noOrder, orderId).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLS_001"));
        readOrder(doctor, encounterId, "CLS-26-9999").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("The catalog should list active services only, grouped by kind, and be closed to other roles")
    void catalog() throws Exception {
        seedCatalog();
        serviceRepository.save(service("T-RETIRED", "Dịch vụ đã ngừng", "LABORATORY", false, false));

        ResultActions listed = mockMvc.perform(get("/api/v1/paraclinical/services")
                .header("Authorization", "Bearer " + doctor().token()));
        listed.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].serviceType").value("IMAGING"))
                .andExpect(jsonPath("$.data[3].serviceType").value("LABORATORY"));

        mockMvc.perform(get("/api/v1/paraclinical/services").header("Authorization", "Bearer " + technician().token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/services")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("The seed script should load the 6-service catalog and be safe to run twice")
    void seedScriptLoadsTheCatalog() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/seed/03_seed_paraclinical_services.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/seed/03_seed_paraclinical_services.sql"));
        }

        assertThat(jdbc.queryForObject("select count(*) from paraclinical_service", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject(
                "select count(*) from paraclinical_service where service_type = 'IMAGING' and requires_media_attachment",
                Integer.class)).isEqualTo(3);
    }

    @Test
    @DisplayName("The same order sent again should answer 200 with the existing order and the replay header, creating nothing")
    void identicalRetryIsReplayed() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, IMG_XRAY)
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        String orderId = orderRepository.findOpenByEncounterId(encounterId).orElseThrow().getOrderId();

        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, IMG_XRAY)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value(orderId))
                .andExpect(jsonPath("$.data.details.length()").value(2));
        // the same services in another order, with a repeated code and stray spaces, are the same order
        placeOrder(doctor, encounterId, "  " + DIAGNOSIS + "  ", IMG_XRAY, " " + LAB_CBC, LAB_CBC)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(orderRepository.count()).isEqualTo(1);
        assertThat(detailRepository.count()).isEqualTo(2);
        assertThat(audits("ADD", orderId)).as("a replay writes no audit entry").hasSize(1);
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
    }

    @Test
    @DisplayName("A retry should still answer with the order after the work on it has moved on")
    void replayAfterProgress() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC);
        accept(technician(), detailIds(orderId).get(0)).andExpect(status().isOk());

        placeOrder(doctor, encounterId, "Nghi ngờ viêm phổi", LAB_CBC)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.details[0].status").value("PROCESSING"));
    }

    @Test
    @DisplayName("A different diagnosis, more services or fewer services is not a retry and should be refused with 409")
    void differentRequestIsNotAReplay() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, IMG_XRAY).andExpect(status().isCreated());

        placeOrder(doctor, encounterId, "Chẩn đoán khác", LAB_CBC, IMG_XRAY)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_002"));
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC, IMG_XRAY, LAB_GLUCOSE)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_002"));
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_002"));

        assertThat(detailRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("Only the examining doctor may even replay an order: another doctor is refused, not shown the order")
    void replayIsNotAWayToReadSomeoneElsesOrder() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());

        placeOrder(doctor(), encounterId, DIAGNOSIS, LAB_CBC)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLI_004"));
    }

    @Test
    @DisplayName("After the doctor has read the results a second order should be accepted, and the encounter waits again")
    void secondOrderAfterTheFirstWasRead() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String first = orderOf(doctor, encounterId, LAB_CBC);
        completeAll(technician, first);

        // the results are in but not read: the encounter still waits and nothing more can be ordered
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        placeOrder(doctor, encounterId, "Cần xét nghiệm bổ sung", IMG_XRAY)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_002"));

        acknowledge(doctor, encounterId, first)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.acknowledgedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.acknowledgedByStaffId").value(doctor.staffId()));
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");

        placeOrder(doctor, encounterId, "Cần xét nghiệm bổ sung", IMG_XRAY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderId").value(org.hamcrest.Matchers.not(first)))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");

        readOrders(doctor, encounterId)
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].orderId").value(first))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[1].status").value("PENDING"))
                .andExpect(jsonPath("$.data[1].acknowledgedAt").doesNotExist());
    }

    @Test
    @DisplayName("Confirming the results should be refused while the order lacks results, and audited as a refusal")
    void acknowledgeNeedsTheResults() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC, IMG_XRAY);
        String line = detailIds(orderId).get(0);

        acknowledge(doctor, encounterId, orderId)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_023"));
        accept(technician, line).andExpect(status().isOk());
        saveResult(technician, line, "HGB 145 g/L", null).andExpect(status().isOk());
        acknowledge(doctor, encounterId, orderId).andExpect(status().isConflict());

        assertThat(orderRepository.findById(orderId).orElseThrow().getAcknowledgedAt()).isNull();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
        assertThat(audits("UPDATE", orderId)).hasSize(2)
                .allSatisfy(entry -> assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    @Test
    @DisplayName("Confirming twice should answer 200 with the replay header and change nothing the second time")
    void acknowledgeTwiceIsReplayed() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC);
        completeAll(technician(), orderId);
        acknowledge(doctor, encounterId, orderId).andExpect(status().isOk());
        java.time.Instant firstTime = orderRepository.findById(orderId).orElseThrow().getAcknowledgedAt();

        acknowledge(doctor, encounterId, orderId)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.acknowledgedAt").isNotEmpty());

        assertThat(orderRepository.findById(orderId).orElseThrow().getAcknowledgedAt()).isEqualTo(firstTime);
        assertThat(audits("UPDATE", orderId)).as("only the first confirmation is audited").hasSize(1);
    }

    @Test
    @DisplayName("Only the examining doctor may confirm, and the order must belong to the encounter in the path")
    void acknowledgeAccess() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String other = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC);
        completeAll(technician(), orderId);

        acknowledge(doctor(), encounterId, orderId)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));
        acknowledge(technician(), encounterId, orderId).andExpect(status().isForbidden());
        acknowledge(staff("NURSE"), encounterId, orderId).andExpect(status().isForbidden());
        acknowledge(doctor, other, orderId).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLS_001"));
        acknowledge(doctor, encounterId, "CLS-26-9999").andExpect(status().isNotFound());

        assertThat(orderRepository.findById(orderId).orElseThrow().getAcknowledgedAt()).isNull();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("AWAITING_LAB");
    }

    @Test
    @DisplayName("An Idempotency-Key should replay its order even after the next cycle, and create nothing new")
    void keyReplaysAcrossCycles() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        Staff technician = technician();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");

        placeOrderWithKey(doctor, encounterId, "key-order-1", DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());
        String first = orderRepository.findOpenByEncounterId(encounterId).orElseThrow().getOrderId();
        completeAll(technician, first);
        acknowledge(doctor, encounterId, first).andExpect(status().isOk());
        placeOrderWithKey(doctor, encounterId, "key-order-2", "Cần xét nghiệm bổ sung", IMG_XRAY)
                .andExpect(status().isCreated());
        assertThat(orderRepository.count()).isEqualTo(2);

        // the answer to the first request was lost and it is sent again, after a whole cycle has passed
        placeOrderWithKey(doctor, encounterId, "key-order-1", DIAGNOSIS, LAB_CBC)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.orderId").value(first))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        placeOrderWithKey(doctor, encounterId, "key-order-2", "Cần xét nghiệm bổ sung", IMG_XRAY)
                .andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(orderRepository.count()).isEqualTo(2);
        assertThat(detailRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("The same key for a different request should be refused with 422, and a new key for the same request while one is open with 409")
    void keyRules() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrderWithKey(doctor, encounterId, "key-1", DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());

        placeOrderWithKey(doctor, encounterId, "key-1", DIAGNOSIS, IMG_XRAY)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("CLS_022"));
        placeOrderWithKey(doctor, encounterId, "key-1", "Chẩn đoán khác", LAB_CBC)
                .andExpect(status().isUnprocessableEntity());
        // another key is another request: the open order is in the way, even if it asks for the same thing
        placeOrderWithKey(doctor, encounterId, "key-2", DIAGNOSIS, LAB_CBC)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLS_002"));

        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A key is per encounter, and an unsafe or too long key is refused with 400")
    void keyScopeAndFormat() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String first = newEncounter(doctor, "IN_PROGRESS");
        String second = newEncounter(doctor, "IN_PROGRESS");

        placeOrderWithKey(doctor, first, "same-key", DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());
        placeOrderWithKey(doctor, second, "same-key", DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());
        placeOrderWithKey(doctor, second, "has space", DIAGNOSIS, LAB_CBC).andExpect(status().isBadRequest());
        placeOrderWithKey(doctor, second, "k".repeat(65), DIAGNOSIS, LAB_CBC).andExpect(status().isBadRequest());

        assertThat(orderRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("The database should keep the orders of an encounter sequential, and acknowledge only a completed order")
    void databaseKeepsOrdersSequential() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String orderId = orderOf(doctor, encounterId, LAB_CBC);

        // a second open order of the same encounter, however it gets there
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "insert into paraclinical_order (order_id, encounter_id, overall_status) values ('CLS-X-0001', ?, 'PENDING')",
                encounterId)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        // a read receipt on an order that is not complete
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "update paraclinical_order set acknowledged_at = now() where order_id = ?", orderId))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        // the same idempotency key twice on one encounter
        completeAll(technician(), orderId);
        acknowledge(doctor, encounterId, orderId).andExpect(status().isOk());
        jdbc.update("update paraclinical_order set idempotency_key = 'k' where order_id = ?", orderId);
        jdbc.update("insert into paraclinical_order (order_id, encounter_id, overall_status, idempotency_key) "
                + "values ('CLS-X-0002', ?, 'PENDING', 'other')", encounterId);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "update paraclinical_order set idempotency_key = 'k', acknowledged_at = now(), overall_status = 'COMPLETED' "
                        + "where order_id = 'CLS-X-0002'")).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
