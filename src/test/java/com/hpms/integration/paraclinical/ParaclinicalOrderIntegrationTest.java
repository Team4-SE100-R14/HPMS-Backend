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
        ParaclinicalOrder order = orderRepository.findByEncounterId(encounterId).orElseThrow();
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
    @DisplayName("A second order for the same encounter should be refused with 409 and leave the first one alone")
    void secondOrderIsRefused() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());

        placeOrder(doctor, encounterId, "Chẩn đoán khác", IMG_XRAY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_002"));

        assertThat(orderRepository.count()).isEqualTo(1);
        assertThat(orderRepository.findByEncounterId(encounterId).orElseThrow().getProvisionalDiagnosis())
                .isEqualTo(DIAGNOSIS);
    }

    @Test
    @DisplayName("Two simultaneous orders for one encounter should produce exactly one order")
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
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(orderRepository.count()).isEqualTo(1);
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
    @DisplayName("The examining doctor should read the order back; another doctor gets 403 and an unordered encounter 404")
    void readingTheOrder() throws Exception {
        seedCatalog();
        Staff doctor = doctor();
        String encounterId = newEncounter(doctor, "IN_PROGRESS");
        String noOrder = newEncounter(doctor, "IN_PROGRESS");
        placeOrder(doctor, encounterId, DIAGNOSIS, LAB_CBC).andExpect(status().isCreated());

        readOrder(doctor, encounterId)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.details[0].serviceName").value("Công thức máu toàn phần (CBC)"));
        readOrder(doctor(), encounterId).andExpect(status().isForbidden());
        readOrder(doctor, noOrder).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLS_001"));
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
}
