package com.hpms.service.inpatient.impl;

import com.hpms.constant.InpatientConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.mapper.BedMapper;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.service.inpatient.BedEventPublisher;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.BedUpdatedNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

@Component
public class BedEventPublisherImpl implements BedEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(BedEventPublisherImpl.class);

    private final BedRepository bedRepository;
    private final AlertPublisher alertPublisher;

    public BedEventPublisherImpl(BedRepository bedRepository, AlertPublisher alertPublisher) {
        this.bedRepository = bedRepository;
        this.alertPublisher = alertPublisher;
    }

    @Override
    public void bedChanged(String bedId) {
        Optional<BedUpdatedNotification> notification = notificationOf(bedId);
        if (notification.isEmpty()) {
            return;
        }
        afterCommit(() -> {
            try {
                alertPublisher.publishBedUpdated(notification.get());
            } catch (RuntimeException e) {
                log.error("Could not tell the ward of bed {} that it changed", bedId, e);
            }
        });
    }

    /** The card is read before the commit, in the transaction that changed the bed; a failure to read is only logged. */
    private Optional<BedUpdatedNotification> notificationOf(String bedId) {
        try {
            return bedRepository.findBedRow(bedId, InpatientConstants.BED_OCCUPANT_STATUS).map(this::notificationOf);
        } catch (RuntimeException e) {
            log.error("Could not read the card of bed {} to tell its ward", bedId, e);
            return Optional.empty();
        }
    }

    private BedUpdatedNotification notificationOf(BedRow bed) {
        List<BedReadingRow> readings = bed.inpatientId() == null
                ? List.of() : bedRepository.findLatestReadings(List.of(bed.inpatientId()));
        BedCardResponse card = BedMapper.toCard(bed, readings);
        return new BedUpdatedNotification(bed.departmentCode(), card);
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
