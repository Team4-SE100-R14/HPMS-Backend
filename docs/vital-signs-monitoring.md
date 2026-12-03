# Vital sign monitoring (UC-REC-05.*)

Backend of bedside vital sign charting, the single-parameter rule engine, the live alert stream and voiding a wrong
sheet. Everything here is inside `HPMS-Backend`; the web client is out of scope and must follow the contract below.

Sources: `HPMS-Docs/SRS.md` REQ-REC-01 to 04, `Biểu mẫu OOAD - nhóm 4.xlsx` (sheet P3A_01_CaSuDung, UC-REC-05.1.a to
05.4.c), `Mô hình Use Case.docx`, `hpms_aws_architecture.drawio`.

## 1. Who can do what

All routes need a Bearer access token of a **Nurse** or a **Doctor**. A patient, sheet or alert is visible only when its
ward is in the `khoaPhongIds` claim of the token; anything else is answered **404** so nothing is revealed about other
wards. Responses carry clinical data and are never cached (`Cache-Control: no-store`).

| Route | Purpose | Use case |
|---|---|---|
| `GET /api/v1/monitoring/inpatients` | patients under treatment in the caller's wards | 05.1.a |
| `GET /api/v1/monitoring/inpatients/{id}/vitals-context` | form context: limits and latest valid sheet | 05.1.a |
| `POST /api/v1/monitoring/vitals` | store a sheet (complete or partial), 201 | 05.1.b, 05.1.c |
| `GET /api/v1/monitoring/inpatients/{id}/vitals` | history, newest first; `includeVoided`, `page`, `size` (max 100) | support for void |
| `POST /api/v1/monitoring/vitals/{id}/void` | void a wrong sheet, body `{"reason": "..."}` | REQ-REC-01 rule 1 (no use case) |
| `GET /api/v1/monitoring/alerts/stream` | SSE stream of the caller's wards | 05.3.a, 05.3.d |
| `GET /api/v1/monitoring/alerts/unacknowledged` | alerts nobody has taken over, at most 200 | 05.3.d |
| `POST /api/v1/monitoring/alerts/{id}/acknowledge` | take an alert over | not in a use case (SRS lifecycle) |

The void and acknowledge routes, and the history route, are not described by any of the 12 use cases. They follow the SRS
rules (REQ-REC-01 business rule 1, the alert lifecycle PhatRa/DaTiepNhan/DaXuLy) and were agreed with the team.

## 2. Rules (REQ-REC-02, REQ-REC-03)

* Each of the six parameters is classified **Normal, Yellow, Red or Missing** against `vital_threshold_config`
  (cached 60 s). A value that was not measured is **never** normal.
* **R1** one Red is a red alert. **R2** no Red and at least `YELLOW_PARAMETER_COUNT` (default 2) Yellow is a yellow alert.
  **R3** otherwise the sheet is stable, or `INCOMPLETE_VITAL_SIGNS` when something was not measured. No score
  (NEWS2, MEWS) is computed.
* A red alert lists only the Red parameters, a yellow alert only the Yellow ones.
* The level of every parameter of every sheet is stored in `vital_parameter_result`.
* A sheet measured **before** a valid sheet that is already charted (a back-fill) keeps its levels but raises no alert
  and does not touch the cooldown.
* Evaluation starts after the commit on a bounded worker pool. Saving waits for it up to 200 ms
  (`hpms.monitoring.evaluation-budget`); a slower evaluation carries on and leaves a `SYSTEM_WARNING` audit entry, a
  failed one a `SYSTEM_WARNING` entry with outcome `FAILURE`. Neither can undo the stored sheet.

## 3. Cooldown (REQ-REC-04)

Per inpatient, parameter and level, 15 minutes (`ALERT_SUPPRESSION_MINUTES`), in Redis (`SET NX EX`), falling back to the
alerts in the database when Redis is down.

* The same parameter at the same level is not alerted again; it is only reported as suppressed in `VITALS_UPDATED`.
* **Yellow to Red** is not held back. A **Yellow after a Red** of the same parameter is held back.
* A parameter that is **Normal** again resets its cooldown; **Missing** does not.
* One alert is created with the parameters that are not held back; when all are held back, no alert.

## 4. Voiding a sheet

A sheet is never edited or deleted (a database trigger enforces it); a wrong one is voided and measured again.

* Allowed for a Nurse or Doctor of the patient's ward, **only while the patient is under treatment**
  (`VIT_011` otherwise). A second void answers `VIT_010` (409). The reason is required, 5 to 255 characters after
  trimming. It is stored with the sheet and in the audit entry (`CANCEL`); measured values are not.
* A voided sheet is left out of the history (unless asked for), of the latest values and of every later evaluation.
* **Alerts it raised are not withdrawn.** They stay open and can be taken over; they are marked `sourceVoided`.
* **The cooldown it started ends**, so that measuring again can alert again, but only for a parameter whose newest alert
  is this sheet's. If a later sheet has alerted the same parameter, the cooldown belongs to that alert and stays.
* The ward is told with `VITALS_VOIDED` (section 5). Evaluations are **not** redone backwards: a sheet that was a
  back-fill only because of the voided one does not raise an alert afterwards.

### Risks to tell the nurses

1. **Measuring again is a second call.** Between the void and the new `POST /vitals` the patient has no newer valid
   sheet; if the second call fails, the bed card stays empty until it succeeds.
2. **A repeated `POST /vitals` stores the sheet twice.** There is no idempotency key; after a network error check the
   history before sending again.
3. **Give the new sheet the time of the new measurement.** If it is given the time of the voided sheet (or any time
   before a valid sheet that is already charted), it counts as a back-fill and **raises no alert even when it is Red**.
4. A sheet voided after the patient was discharged is not possible; the record stays as charted.

## 5. The alert stream

`GET /api/v1/monitoring/alerts/stream`. Optional header `Last-Event-ID`. One stream per screen, at most 5 per user. A
token without a ward is refused with 403.

Two ways to authenticate, because the browser `EventSource` cannot send the Bearer header:

* **fetch-based client:** send `Authorization: Bearer <access token>`.
* **`EventSource`:** call `POST /api/v1/auth/stream-tickets` with `{"stream":"ALERTS"}` (and the Bearer header), then open
  `/api/v1/monitoring/alerts/stream?ticket=<ticket>`. A ticket is valid for 30 seconds, works once, opens only the stream it
  was issued for, and ends with the access token it came from. `EventSource` reconnects to the same URL, whose ticket is
  already spent, so on `error` close it, fetch a new ticket (refreshing the token first if needed) and open a new one.
  `EventSource` cannot set `Last-Event-ID` on a new connection: read `/alerts/unacknowledged` after reconnecting.
  The same endpoint serves `{"stream":"ENCOUNTER_QUEUE"}` for `/api/v1/encounters/queue/stream` and
  `{"stream":"PARACLINICAL_EVENTS"}` (doctors only) for `/api/v1/paraclinical/events`.

| Event | `id:` | Data | Meaning |
|---|---|---|---|
| `CLINICAL_ALERT` | yes | `sequence, alertId, alertCode, severity (RED/YELLOW), vitalsId, inpatientId, patientCode, patientName, department, room, bed, location, detectedAt, raisesPriority, parameters[{parameter,value,level}]` | open a banner |
| `VITALS_UPDATED` | no | `vitalsId, inpatientId, department, room, bed, measuredAt, readings[...], suppressed[...]` | silent refresh of the bed card, for every valid sheet |
| `ALERT_ACKNOWLEDGED` | no | `alertId, alertCode, department, acknowledgedAt, acknowledgedByStaffId` | close the banner |
| `VITALS_VOIDED` | no | `vitalsId, inpatientId, department, room, bed, voidedAt, alertIds[], current{vitalsId,measuredAt,readings[...]} or null` | show `current` instead; mark the alerts in `alertIds` as resting on a voided sheet; `current: null` when no valid sheet is left |
| `RESYNC` | no | `{"reason":"REPLAY_INCOMPLETE"}` | read `/alerts/unacknowledged` |

Notes for the client:

* The frame id is `SoThuTuSuKien`: one counter for all wards, so one `Last-Event-ID` is enough for every ward in the token.
* Each ward replays the last **5 minutes or 500 alerts**. `RESYNC` follows the replay when the buffer cannot prove it
  covers the gap (trimmed, the id's alert is older than the window or unknown, or the id is ahead of the counter).
  Events without an id are never replayed: after a reconnect also read `/alerts/unacknowledged` and the form context.
* `: ping` every 30 s. The server closes the stream when the access token expires or its session is revoked; refresh the
  token and reconnect with `Last-Event-ID`.
* The frames name the patient and the bed. They never carry an identity number, phone number, insurance number or address.
* `severity` is stored and sent as `RED` / `YELLOW` (the data dictionary says `RED_ALERT` / `YELLOW_ALERT`; the database
  constraint of `medical_alert.severity` predates it).

## 6. Operations

* The stream lives in the memory of one node. With more than one node, frames must travel through Redis pub/sub; the
  counter and the replay buffer are already shared.
* Nginx must not buffer the stream (the response sends `X-Accel-Buffering: no`); raise its read timeout above 30 s.
* A ticket is in the URL, so Nginx must not write the query string of the stream URLs to its access log (log `$uri`, not
  `$request` or `$request_uri`). The application never logs query strings; responses send `Referrer-Policy: no-referrer`.
* If Redis loses its data the counter resumes above the highest `medical_alert.event_sequence`.
* Thresholds and policy are rows of `vital_threshold_config` and `monitoring_setting`; a change reaches the engine within
  a minute. There is no administration screen yet.
* Known race: an alert is numbered after its commit. If two alerts are numbered a few milliseconds apart and a client
  disconnects exactly between them it can miss the older one; it is still in `/alerts/unacknowledged`.

## 7. Error codes

`VIT_001` sheet not found, `VIT_006` inpatient not found (also for another ward), `VIT_007` not under treatment,
`VIT_010` already voided, `VIT_011` void not allowed, `ALT_001` alert not found. See `ERROR_CODES.md`.
