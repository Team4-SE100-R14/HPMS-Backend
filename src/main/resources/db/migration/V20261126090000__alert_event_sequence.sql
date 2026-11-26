-- ==============================================================================
-- Migration V20261126090000: Event sequence of an alert (UC-REC-05.3.a, 05.3.d)
-- ==============================================================================

-- SoThuTuSuKien of the data dictionary: the number the alert was broadcast under, used as the SSE event id. It comes
-- from one counter shared by every ward, so a client that resumes with a single Last-Event-ID gets a total order even
-- when its token covers several wards. It is set when the alert is broadcast, so it is NULL for an alert that was
-- stored but could not be sent.
ALTER TABLE medical_alert ADD COLUMN event_sequence BIGINT;

CREATE UNIQUE INDEX uq_alert_event_sequence ON medical_alert(event_sequence) WHERE event_sequence IS NOT NULL;
