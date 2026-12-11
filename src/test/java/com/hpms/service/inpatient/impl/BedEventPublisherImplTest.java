package com.hpms.service.inpatient.impl;

import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.enums.BedCardStatus;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.BedUpdatedNotification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The frame of a bed that changed: read before the commit, sent after it, never sent for a rollback. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BedEventPublisherImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final String BED_ID = "Bed-302A";

    @Mock private BedRepository bedRepository;
    @Mock private AlertPublisher alertPublisher;

    private BedEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        publisher = new BedEventPublisherImpl(bedRepository, alertPublisher);
        when(bedRepository.findBedRow(BED_ID, "UNDER_TREATMENT")).thenReturn(Optional.of(
                new BedRow(BED_ID, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "OCCUPIED", "BA-26-0058",
                        "BN-26-0901", "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", NOW, NOW)));
        when(bedRepository.findLatestReadings(any())).thenReturn(List.of());
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("Nothing is sent before the commit; after it the ward gets the card of the bed")
    void sentAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.bedChanged(BED_ID);
        verifyNoInteractions(alertPublisher);

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        ArgumentCaptor<BedUpdatedNotification> frame = ArgumentCaptor.forClass(BedUpdatedNotification.class);
        verify(alertPublisher).publishBedUpdated(frame.capture());
        assertThat(frame.getValue().departmentCode()).isEqualTo("DEP_INPATIENT");
        BedCardResponse card = frame.getValue().card();
        assertThat(card.bedId()).isEqualTo(BED_ID);
        assertThat(card.inpatientId()).isEqualTo("BA-26-0058");
        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.INCOMPLETE);
    }

    @Test
    @DisplayName("A transaction that rolls back never reaches afterCommit, so the ward is told nothing")
    void nothingForRollback() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.bedChanged(BED_ID);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    @Test
    @DisplayName("Outside a transaction the frame is sent at once")
    void sentAtOnceWithoutTransaction() {
        publisher.bedChanged(BED_ID);

        verify(alertPublisher).publishBedUpdated(any());
    }

    @Test
    @DisplayName("A failure to send is only logged: the change that was committed stands")
    void failureToSendIsSwallowed() {
        doThrow(new IllegalStateException("stream is down")).when(alertPublisher).publishBedUpdated(any());
        TransactionSynchronizationManager.initSynchronization();

        publisher.bedChanged(BED_ID);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(alertPublisher).publishBedUpdated(any());
    }

    @Test
    @DisplayName("A bed that cannot be read sends nothing and does not fail the change")
    void unreadableBedSendsNothing() {
        when(bedRepository.findBedRow(anyString(), anyString())).thenThrow(new IllegalStateException("db is down"));

        publisher.bedChanged(BED_ID);

        verifyNoInteractions(alertPublisher);
    }
}
