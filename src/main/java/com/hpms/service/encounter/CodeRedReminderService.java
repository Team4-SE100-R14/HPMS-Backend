package com.hpms.service.encounter;

/**
 * Reminds the front desk, once per visit, that the identity of a Code Red patient is about to be due.
 */
public interface CodeRedReminderService {

    /**
     * Finds the Code Red visits whose identity is due within the configured time, or already overdue, that were not
     * reminded before, marks them in one transaction, and after the commit tells the screens. A screen that cannot
     * be told does not stop the others; the list of visits without an identity still shows the case.
     *
     * @return how many visits were reminded
     */
    int remindDueSoon();
}
