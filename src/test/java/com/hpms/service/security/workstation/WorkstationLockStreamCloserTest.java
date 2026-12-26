package com.hpms.service.security.workstation;

import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.paraclinical.ParaclinicalEventStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link WorkstationLockStreamCloser}.
 */
@ExtendWith(MockitoExtension.class)
class WorkstationLockStreamCloserTest {

    @Mock private AlertStreamHub alertStreams;
    @Mock private EncounterQueueStream queueStreams;
    @Mock private ParaclinicalEventStream paraclinicalStreams;
    @InjectMocks private WorkstationLockStreamCloser streamCloser;

    /** Verifies a stream opened before the last refresh is closed together with the current one. */
    @Test
    @DisplayName("Closes the streams of every session of the locked workstation")
    void shouldCloseStreamsOfEverySession() {
        streamCloser.closeStreamsOfLockedWorkstation(new WorkstationLockedEvent(List.of("ses_current", "ses_older")));

        verify(alertStreams).closeSession("ses_current");
        verify(queueStreams).closeSessionStreams("ses_current");
        verify(paraclinicalStreams).closeSession("ses_current");
        verify(alertStreams).closeSession("ses_older");
        verify(queueStreams).closeSessionStreams("ses_older");
        verify(paraclinicalStreams).closeSession("ses_older");
    }
}
