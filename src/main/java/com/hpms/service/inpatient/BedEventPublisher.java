package com.hpms.service.inpatient;

/** Tells the boards of a ward that a bed changed, once the change is stored. */
public interface BedEventPublisher {

    /**
     * Reads the card of the bed in the current transaction, so it shows what the transaction stored, and sends it to
     * the boards of the bed's ward after the transaction commits. A transaction that rolls back sends nothing, and a
     * failure to send is logged and never undoes the change.
     */
    void bedChanged(String bedId);
}
