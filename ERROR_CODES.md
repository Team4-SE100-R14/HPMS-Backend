# Error Codes

## 1. Architecture Overview

HPMS uses a centralized, domain-driven error handling architecture:

```
                  ┌────────────────────────┐
                  │     BaseErrorCode      │  (Interface: code, message, httpStatus)
                  └───────────┬────────────┘
                              │
               ┌──────────────┴──────────────┐
               │                             │
    ┌──────────▼───────────┐      ┌──────────▼───────────┐
    │   SystemErrorCode    │      │  Domain Error Codes  │ (PAT, CLI, VIT, ALT, etc.)
    └──────────────────────┘      └──────────────────────┘

                              ▲
                              │ wraps
                  ┌───────────┴────────────┐
                  │     BaseException      │  (RuntimeException holding code & status)
                  └───────────┬────────────┘
                              │
                  ┌───────────▼────────────┐
                  │      AppException      │  (General application exception)
                  └───────────┬────────────┘
                              │ caught by
                  ┌───────────▼────────────┐
                  │ GlobalExceptionHandler │  (@RestControllerAdvice)
                  └───────────┬────────────┘
                              │ serializes
                  ┌───────────▼────────────┐
                  │     BaseResponse<T>    │  (Uniform success, pagination & error envelope)
                  └────────────────────────┘
```

### Standard BaseResponse Format

- **Success (`success: true`)**:
```json
{
  "timestamp": "2026-10-30T11:43:00.123456Z",
  "status": 200,
  "success": true,
  "message": "Success",
  "data": { ... }
}
```

- **Paginated Success (`success: true`)**:
```json
{
  "timestamp": "2026-10-30T11:43:00.123456Z",
  "status": 200,
  "success": true,
  "message": "Success",
  "data": [ ... ],
  "pagination": {
    "page": 0,
    "size": 20,
    "totalElements": 100,
    "totalPages": 5,
    "hasNext": true,
    "hasPrevious": false
  }
}
```

- **Failure (`success: false`)**:
```json
{
  "timestamp": "2026-10-30T11:43:00.123456Z",
  "status": 404,
  "success": false,
  "errorCode": "SYS_003",
  "message": "Resource not found"
}
```

---

## System (`SystemErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| INTERNAL_ERROR | SYS_001 | An unexpected internal error occurred |
| VALIDATION_ERROR | SYS_002 | Validation failed |
| RESOURCE_NOT_FOUND | SYS_003 | Resource not found |
| METHOD_NOT_ALLOWED | SYS_004 | HTTP method not supported |
| DATABASE_ERROR | SYS_005 | Database operation failed |
| INVALID_PARAMETER | SYS_006 | Invalid parameter provided |
| RESOURCE_CONFLICT | SYS_007 | Resource conflict or duplicate entry |
| UNAUTHORIZED | SYS_008 | Authentication required or invalid credentials |
| FORBIDDEN | SYS_009 | Access denied: Insufficient permissions |
| RATE_LIMIT_EXCEEDED | SYS_010 | Too many requests. Please slow down. |
| MALFORMED_REQUEST | SYS_011 | Malformed or unreadable request payload |
| UNSUPPORTED_MEDIA_TYPE | SYS_012 | Unsupported media type |

## Authentication & MFA (`AuthErrorCode`)

| Enum Name | Code | HTTP | Message |
|---|---|---|---|
| INVALID_CREDENTIALS | AUTH_001 | 401 | Thông tin đăng nhập không hợp lệ (same for wrong password and unknown username) |
| ACCOUNT_LOCKED | AUTH_002 | 423 | Tài khoản đang bị khóa tạm thời do nhập sai quá nhiều lần (5 wrong passwords, 15 minutes) |
| ACCOUNT_DISABLED | AUTH_003 | 403 | Tài khoản đã bị vô hiệu hóa |
| MFA_SESSION_INVALID | AUTH_004 | 401 | MFA-pending session is missing, expired (10 min) or was cancelled |
| MFA_CODE_INVALID | AUTH_005 | 401 | Mã xác thực không hợp lệ hoặc đã hết hạn |
| MFA_ATTEMPTS_EXCEEDED | AUTH_006 | 401 | Nhập sai mã xác thực quá 3 lần; the MFA-pending session is cancelled |
| MFA_ALREADY_ENROLLED | AUTH_007 | 409 | Account has already completed MFA setup |
| MFA_NOT_ENROLLED | AUTH_008 | 409 | Account has not completed MFA setup |
| MFA_SETUP_NOT_STARTED | AUTH_009 | 400 | `/mfa/setup` was not called, or the temporary secret expired |
| RECOVERY_CODE_INVALID | AUTH_010 | 401 | Mã khôi phục không hợp lệ hoặc đã dùng hết |
| REFRESH_TOKEN_INVALID | AUTH_011 | 401 | Refresh token missing, unknown, expired, revoked or already rotated (reuse revokes the whole token family); the reason is never disclosed |
| CURRENT_PASSWORD_INCORRECT | AUTH_012 | 400 | The current password given to change-password is wrong (repeated failures lock the account like failed logins, AUTH_002) |
| NEW_PASSWORD_UNCHANGED | AUTH_013 | 400 | The new password equals the current one |

## Account Management (`AccountErrorCode`)

| Enum Name | Code | HTTP | Message |
|---|---|---|---|
| STAFF_NOT_FOUND | ACC_001 | 404 | Không tìm thấy nhân viên |
| PHONE_ALREADY_USED | ACC_002 | 409 | Phone number already belongs to another staff member (found through the blind index) |
| CITIZEN_ID_ALREADY_USED | ACC_003 | 409 | Citizen id already belongs to another staff member |
| ROLE_NOT_ALLOWED | ACC_004 | 400 | Only DOCTOR, NURSE, PARACLINICAL_TECHNICIAN and RECEPTIONIST accounts can be created |
| DEPARTMENT_NOT_FOUND | ACC_005 | 400 | A department code does not exist or is inactive |
| SELF_MANAGEMENT_FORBIDDEN | ACC_006 | 403 | An administrator cannot lock, reset the password of, or reset the MFA of their own account; the refusal is audited |
| ACCOUNT_ALREADY_LOCKED | ACC_007 | 409 | Tài khoản đã bị khoá |
| ACCOUNT_NOT_LOCKED | ACC_008 | 409 | Tài khoản không ở trạng thái bị khoá |
| STAFF_HAS_NO_ACCOUNT | ACC_009 | 409 | The staff profile has no login account |
| NOTHING_TO_UPDATE | ACC_010 | 400 | An update request with no changeable field |
| REASON_TOO_SHORT | ACC_011 | 400 | The MFA reset justification is shorter than 10 characters |
| REGISTRATION_REJECTED | ACC_012 | 422 | Patient self-registration: the code, citizen id or date of birth does not match a record, or the record already has an account. One answer for every case, so nothing can be learned from it |
| TOO_MANY_ATTEMPTS | ACC_013 | 429 | Too many self-registration attempts for the patient code or from the address |
| PATIENT_HAS_NO_ACCOUNT | ACC_015 | 409 | The patient record exists but the patient has not opened a login yet, so there is nothing to lock or reset |
| RATE_LIMITER_UNAVAILABLE | ACC_014 | 503 | The attempt counter (Redis) cannot be reached, so the request is refused instead of going unchecked |

## Patient & Health Booklet (`PatientErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| PATIENT_NOT_FOUND | PAT_001 | Patient record not found (HTTP 404) |
| CITIZEN_ID_ALREADY_EXISTS | PAT_002 | Số CCCD đã được sử dụng cho bệnh nhân khác (HTTP 409; registration, UC-ADM-02) |
| HEALTH_BOOKLET_NOT_FOUND | PAT_003 | Personal health booklet not found |
| HEALTH_BOOKLET_ALREADY_EXISTS | PAT_004 | Health booklet already initialized for patient |
| HEALTH_BOOKLET_LOCKED | PAT_005 | Health booklet is archived or locked for editing |
| PII_UNMASK_FORBIDDEN | PAT_006 | Bạn không có quyền xem thông tin định danh đầy đủ của bệnh nhân này (HTTP 403; every refusal is audited) |
| PII_VALUE_NOT_SET | PAT_007 | The patient has no value for the requested attribute (HTTP 404) |
| PII_DECRYPTION_FAILED | PAT_008 | The stored value could not be decrypted; deliberately generic, the cause is only in the server log and the audit trail (HTTP 500) |
| INSURANCE_NUMBER_ALREADY_EXISTS | PAT_009 | Số thẻ BHYT đã được sử dụng cho bệnh nhân khác (HTTP 409) |
| SEARCH_CRITERIA_INVALID | PAT_010 | Patient lookup must use exactly one of: CCCD, phone number, or full name with date of birth (HTTP 400) |
| REGISTRATION_BUSY | PAT_011 | Registration failed after 3 attempts because the database was busy; the receptionist should retry shortly (HTTP 503) |
| INVALID_BLOOD_TYPE | PAT_012 | Invalid blood type provided (planned, not yet in code) |

## Clinical Consultation (`ClinicalErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ENCOUNTER_NOT_FOUND | CLI_001 | Clinical consultation encounter not found |
| ENCOUNTER_ALREADY_FINALIZED | CLI_002 | Clinical encounter has already been completed and locked |
| INVALID_ICD10_CODE | CLI_003 | Invalid ICD-10 diagnostic code provided |
| DOCTOR_NOT_ASSIGNED | CLI_004 | Attending physician is not assigned to this encounter |
| DIAGNOSIS_REQUIRED | CLI_005 | Clinical diagnosis is required before closing encounter |

## Vital Signs Telemetry (`VitalSignErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| VITAL_SIGN_NOT_FOUND | VIT_001 | Vital sign record not found |
| PHYSIOLOGICAL_VALUE_OUT_OF_BOUNDS | VIT_002 | Physiological value is outside humanly possible limits |
| DEVICE_NOT_RECOGNIZED | VIT_003 | Telemetry monitor device is not paired or recognized |
| SPO2_VALUE_INVALID | VIT_004 | SpO2 oxygen saturation percentage must be between 0 and 100 |
| BLOOD_PRESSURE_INVALID | VIT_005 | Systolic pressure must be greater than diastolic pressure |

## Emergency Alert Engine (`AlertErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ALERT_NOT_FOUND | ALT_001 | Emergency medical alert not found |
| ALERT_ALREADY_ACKNOWLEDGED | ALT_002 | Emergency alert has already been acknowledged |
| ALERT_ALREADY_RESOLVED | ALT_003 | Emergency alert is already marked resolved |
| CRITICAL_LEVEL_INVALID | ALT_004 | Invalid emergency triage severity level |

## Appointment Booking (`AppointmentErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| APPOINTMENT_NOT_FOUND | APPT_001 | Appointment booking not found |
| SLOT_UNAVAILABLE | APPT_002 | Selected appointment time slot is already fully booked |
| BOOKING_WINDOW_INVALID | APPT_003 | Appointment date is outside permissible scheduling window |
| APPOINTMENT_ALREADY_CHECKED_IN | APPT_004 | Patient has already checked in for this appointment |
| CHECK_IN_WINDOW_EXPIRED | APPT_005 | Appointment check-in grace period has expired |
| CANCELLATION_DEADLINE_PASSED | APPT_006 | Appointment cancellation deadline has passed |
| PATIENT_DOUBLE_BOOKING | APPT_007 | Patient already has an appointment booked for this time slot |

## Prescription & Pharmacy (`PrescriptionErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| PRESCRIPTION_NOT_FOUND | RX_001 | Medical prescription not found |
| DRUG_ALLERGY_CONTRAINDICATION | RX_002 | Drug-allergy contraindication detected for patient |
| DRUG_INTERACTION_CONFLICT | RX_003 | Dangerous drug-drug interaction conflict detected |
| DOSAGE_EXCEEDS_SAFE_LIMIT | RX_004 | Prescribed medication dosage exceeds safe clinical threshold |
| PRESCRIPTION_ALREADY_DISPENSED | RX_005 | Prescription has already been dispensed by pharmacy and cannot be altered |

## Laboratory & Paraclinical (`LabErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| LAB_ORDER_NOT_FOUND | LAB_001 | Paraclinical lab order not found |
| LAB_ORDER_ALREADY_PROCESSED | LAB_002 | Paraclinical test order has already been processed |
| INVALID_TEST_PANEL | LAB_003 | Unrecognized diagnostic test panel |
| LAB_RESULT_VALUE_INVALID | LAB_004 | Lab result value format is invalid for metric type |
