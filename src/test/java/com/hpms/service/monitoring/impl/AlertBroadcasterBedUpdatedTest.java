package com.hpms.service.monitoring.impl;

import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.service.monitoring.AlertReplayBuffer;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.monitoring.BedUpdatedNotification;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** The frame of a changed bed on the live stream: its name, its ward, no id, and the card inside. */
class AlertBroadcasterBedUpdatedTest {

    private final AlertStreamHub hub = mock(AlertStreamHub.class);
    private final AlertReplayBuffer replayBuffer = mock(AlertReplayBuffer.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final AlertBroadcaster broadcaster = new AlertBroadcaster(replayBuffer, hub,
            mock(MedicalAlertRepository.class), objectMapper, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    @DisplayName("BED_UPDATED goes to the ward of the bed without an id, is not kept for replay and carries the card")
    void bedUpdatedFrame() {
        BedCardResponse card = new BedCardResponse("Bed-302A", "302A", BedStatus.OCCUPIED, BedCardStatus.INCOMPLETE,
                "BA-26-0058", "BN-26-0901", "Nguyễn Văn An", null, List.of(new VitalReading("SPO2", null, "MISSING")));

        broadcaster.publishBedUpdated(new BedUpdatedNotification("DEP_INPATIENT", card));

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(hub).broadcast(eq("DEP_INPATIENT"), isNull(), eq(MonitoringConstants.EVENT_BED_UPDATED),
                json.capture());
        assertThat(MonitoringConstants.EVENT_BED_UPDATED).isEqualTo("BED_UPDATED");
        JsonNode tree = objectMapper.readTree(json.getValue());
        assertThat(tree.get("department").asString()).isEqualTo("DEP_INPATIENT");
        assertThat(tree.get("card").get("bedId").asString()).isEqualTo("Bed-302A");
        assertThat(tree.get("card").get("bedStatus").asString()).isEqualTo("OCCUPIED");
        assertThat(tree.get("card").get("cardStatus").asString()).isEqualTo("INCOMPLETE");
        assertThat(tree.get("card").get("readings").get(0).get("level").asString()).isEqualTo("MISSING");
        verifyNoInteractions(replayBuffer);
    }
}
