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
  "message": "Không tìm thấy tài nguyên"
}
```

---

## System (`SystemErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| INTERNAL_ERROR | SYS_001 | Đã xảy ra lỗi hệ thống không mong muốn. Vui lòng thử lại sau. |
| VALIDATION_ERROR | SYS_002 | Dữ liệu không hợp lệ |
| RESOURCE_NOT_FOUND | SYS_003 | Không tìm thấy tài nguyên |
| METHOD_NOT_ALLOWED | SYS_004 | Phương thức HTTP không được hỗ trợ |
| DATABASE_ERROR | SYS_005 | Thao tác với cơ sở dữ liệu thất bại |
| INVALID_PARAMETER | SYS_006 | Tham số không hợp lệ |
| RESOURCE_CONFLICT | SYS_007 | Dữ liệu xung đột hoặc đã tồn tại; cũng trả về khi dữ liệu vừa được yêu cầu khác cập nhật, cần thử lại (HTTP 409) |
| UNAUTHORIZED | SYS_008 | Cần đăng nhập hoặc thông tin đăng nhập không hợp lệ |
| FORBIDDEN | SYS_009 | Bạn không có quyền thực hiện thao tác này |
| RATE_LIMIT_EXCEEDED | SYS_010 | Bạn gửi quá nhiều yêu cầu. Vui lòng thử lại sau. |
| MALFORMED_REQUEST | SYS_011 | Nội dung yêu cầu sai định dạng hoặc không đọc được |
| UNSUPPORTED_MEDIA_TYPE | SYS_012 | Định dạng nội dung không được hỗ trợ |
| STORAGE_UNAVAILABLE | SYS_013 | Dịch vụ lưu trữ tệp tạm thời không khả dụng. Vui lòng thử lại sau. (HTTP 503) |

## Authentication & MFA (`AuthErrorCode`)

| Enum Name | Code | HTTP | Message |
|---|---|---|---|
| INVALID_CREDENTIALS | AUTH_001 | 401 | Thông tin đăng nhập không hợp lệ (cùng một thông báo cho sai mật khẩu và tên đăng nhập không tồn tại) |
| ACCOUNT_LOCKED | AUTH_002 | 423 | Tài khoản đang bị khóa tạm thời do nhập sai quá nhiều lần (nhân viên sai 5 lần, bệnh nhân sai 10 lần; khóa 15 phút) |
| ACCOUNT_DISABLED | AUTH_003 | 403 | Tài khoản đã bị vô hiệu hóa |
| MFA_SESSION_INVALID | AUTH_004 | 401 | Phiên xác thực không hợp lệ hoặc đã hết hạn (10 phút). Vui lòng đăng nhập lại. |
| MFA_CODE_INVALID | AUTH_005 | 401 | Mã xác thực không hợp lệ hoặc đã hết hạn |
| MFA_ATTEMPTS_EXCEEDED | AUTH_006 | 401 | Nhập sai mã xác thực quá 3 lần; phiên chờ xác thực bị hủy |
| MFA_ALREADY_ENROLLED | AUTH_007 | 409 | Tài khoản đã thiết lập xác thực 2 bước |
| MFA_NOT_ENROLLED | AUTH_008 | 409 | Tài khoản chưa thiết lập xác thực 2 bước |
| MFA_SETUP_NOT_STARTED | AUTH_009 | 400 | Chưa khởi tạo thiết lập xác thực 2 bước hoặc phiên thiết lập đã hết hạn |
| RECOVERY_CODE_INVALID | AUTH_010 | 401 | Mã khôi phục không hợp lệ hoặc đã dùng hết |
| REFRESH_TOKEN_INVALID | AUTH_011 | 401 | Phiên đăng nhập không hợp lệ hoặc đã hết hạn: refresh token thiếu, không tồn tại, hết hạn, bị thu hồi hoặc đã được xoay (dùng lại sẽ thu hồi cả chuỗi token); lý do không bao giờ được trả về |
| CURRENT_PASSWORD_INCORRECT | AUTH_012 | 400 | Mật khẩu hiện tại không đúng (nhập sai nhiều lần sẽ khóa tài khoản như đăng nhập sai, AUTH_002) |
| NEW_PASSWORD_UNCHANGED | AUTH_013 | 400 | Mật khẩu mới phải khác mật khẩu hiện tại |

**Stream tickets** (`POST /api/v1/auth/stream-tickets`, then `?ticket=` on a stream URL) add no code of their own:

* Issuing a ticket for a stream the caller may not open (wrong role, or no ward for the alert stream) answers `SYS_009` (403).
* A stream URL whose ticket is unknown, already used, expired, issued for the other stream, or whose session was
  revoked answers `SYS_008` (401). The reason is never returned; the client gets a new ticket and tries again.

## Account Management (`AccountErrorCode`)

| Enum Name | Code | HTTP | Message |
|---|---|---|---|
| STAFF_NOT_FOUND | ACC_001 | 404 | Không tìm thấy nhân viên |
| PHONE_ALREADY_USED | ACC_002 | 409 | Số điện thoại đã được sử dụng bởi nhân viên khác (kiểm tra bằng blind index) |
| CITIZEN_ID_ALREADY_USED | ACC_003 | 409 | Số CCCD đã được sử dụng bởi nhân viên khác |
| ROLE_NOT_ALLOWED | ACC_004 | 400 | Vai trò không hợp lệ: chỉ được tạo Bác sĩ, Điều dưỡng, Kỹ thuật viên cận lâm sàng hoặc Nhân viên tiếp đón |
| DEPARTMENT_NOT_FOUND | ACC_005 | 400 | Khoa/phòng không tồn tại hoặc đã ngừng hoạt động |
| SELF_MANAGEMENT_FORBIDDEN | ACC_006 | 403 | Quản trị viên không được tự khóa, đặt lại mật khẩu hay đặt lại MFA trên chính tài khoản của mình; lần từ chối được ghi nhật ký |
| ACCOUNT_ALREADY_LOCKED | ACC_007 | 409 | Tài khoản đã bị khoá |
| ACCOUNT_NOT_LOCKED | ACC_008 | 409 | Tài khoản không ở trạng thái bị khoá |
| STAFF_HAS_NO_ACCOUNT | ACC_009 | 409 | Nhân viên chưa có tài khoản đăng nhập |
| NOTHING_TO_UPDATE | ACC_010 | 400 | Không có thông tin nào cần cập nhật |
| REASON_TOO_SHORT | ACC_011 | 400 | Lý do giải trình phải có độ dài tối thiểu 10 ký tự |
| REGISTRATION_REJECTED | ACC_012 | 422 | Đăng ký tài khoản bệnh nhân: mã bệnh nhân, số CCCD hoặc ngày sinh không khớp hồ sơ, hoặc hồ sơ đã có tài khoản; cùng một thông báo cho mọi trường hợp |
| TOO_MANY_ATTEMPTS | ACC_013 | 429 | Bạn đã thử quá nhiều lần theo mã bệnh nhân hoặc theo địa chỉ. Vui lòng thử lại sau. |
| PATIENT_HAS_NO_ACCOUNT | ACC_015 | 409 | Bệnh nhân chưa có tài khoản đăng nhập nên không có gì để khóa hay đặt lại |
| RATE_LIMITER_UNAVAILABLE | ACC_014 | 503 | Hệ thống tạm thời không thể xử lý yêu cầu này (bộ đếm số lần thử trên Redis không truy cập được nên yêu cầu bị từ chối thay vì để không kiểm soát) |

## Patient & Health Booklet (`PatientErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| PATIENT_NOT_FOUND | PAT_001 | Không tìm thấy hồ sơ bệnh nhân |
| CITIZEN_ID_ALREADY_EXISTS | PAT_002 | Số CCCD đã được sử dụng cho bệnh nhân khác (HTTP 409; đăng ký bệnh nhân, UC-ADM-02) |
| HEALTH_BOOKLET_NOT_FOUND | PAT_003 | Không tìm thấy sổ sức khỏe cá nhân |
| HEALTH_BOOKLET_ALREADY_EXISTS | PAT_004 | Sổ sức khỏe đã được khởi tạo cho bệnh nhân này |
| HEALTH_BOOKLET_LOCKED | PAT_005 | Sổ sức khỏe đã được lưu trữ hoặc bị khóa, không thể chỉnh sửa |
| PII_UNMASK_FORBIDDEN | PAT_006 | Bạn không có quyền xem thông tin định danh đầy đủ của bệnh nhân này (HTTP 403; mọi lần từ chối đều được ghi nhật ký) |
| PII_VALUE_NOT_SET | PAT_007 | Bệnh nhân chưa có giá trị cho thông tin này (HTTP 404) |
| PII_DECRYPTION_FAILED | PAT_008 | Không thể hiển thị thông tin lúc này. Vui lòng thử lại sau hoặc liên hệ Quản trị viên (HTTP 500; cố ý để chung chung, nguyên nhân chỉ có trong log máy chủ và nhật ký kiểm toán) |
| INSURANCE_NUMBER_ALREADY_EXISTS | PAT_009 | Số thẻ BHYT đã được sử dụng cho bệnh nhân khác (HTTP 409) |
| SEARCH_CRITERIA_INVALID | PAT_010 | Chỉ tìm theo một trong các tiêu chí: số CCCD, số điện thoại, hoặc họ tên kèm ngày sinh (HTTP 400) |
| REGISTRATION_BUSY | PAT_011 | Hệ thống đang bận do nhiều lượt đăng ký cùng lúc. Vui lòng thử lại sau ít phút (HTTP 503; đã thử 3 lần) |
| INVALID_BLOOD_TYPE | PAT_012 | Nhóm máu không hợp lệ (dự kiến, chưa có trong code) |
| HEALTH_RECORD_ACCESS_FORBIDDEN | PAT_013 | Bạn không có quyền xem hồ sơ sức khỏe ngoài tài khoản đã đăng ký (HTTP 403; cổng bệnh nhân, mã bệnh nhân khác với tài khoản đăng nhập) |
| PATIENT_ACCOUNT_NOT_LINKED | PAT_014 | Tài khoản chưa được liên kết với hồ sơ bệnh nhân. Vui lòng liên hệ bệnh viện (HTTP 404) |
| PORTAL_RESULT_NOT_FOUND | PAT_016 | Không tìm thấy kết quả cận lâm sàng này trong hồ sơ của bạn (HTTP 404; cùng một câu trả lời cho kết quả hoặc tệp không tồn tại, của bệnh nhân khác hoặc chưa được bác sĩ xác nhận) |
| PORTAL_ENCOUNTER_NOT_FOUND | PAT_015 | Không tìm thấy lượt khám đã hoàn tất này trong hồ sơ của bạn (HTTP 404; cùng một câu trả lời cho lượt khám không tồn tại, của bệnh nhân khác hoặc chưa hoàn tất) |

## Visit Reception & Queue (`EncounterErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| OPEN_ENCOUNTER_EXISTS | ENC_001 | Bệnh nhân đã có một lượt khám đang chờ hoặc đang thực hiện. Vui lòng hoàn tất lượt khám đó trước (HTTP 409; tiếp nhận, UC-ADM-03) |
| HEALTH_RECORD_MISSING | ENC_002 | Bệnh nhân chưa có hồ sơ sức khỏe nên chưa thể tiếp nhận. Vui lòng liên hệ Quản trị viên (HTTP 409) |
| QUEUE_DEPARTMENT_UNAVAILABLE | ENC_003 | Khoa tiếp nhận hiện không khả dụng. Vui lòng liên hệ Quản trị viên (HTTP 503; khoa Cấp cứu hoặc Ngoại trú thiếu hoặc đã ngừng hoạt động) |
| QUEUE_BUSY | ENC_004 | Hệ thống đang bận do nhiều lượt tiếp nhận cùng lúc. Vui lòng thử lại sau ít phút (HTTP 503; đã thử 3 lần) |
| QUEUE_DEPARTMENT_FORBIDDEN | ENC_005 | Bạn không có quyền xem hàng đợi của khoa này (HTTP 403; điều dưỡng và bác sĩ chỉ xem hàng đợi của khoa mình) |
| ENCOUNTER_ALREADY_TAKEN | ENC_006 | Bệnh nhân này đã được bác sĩ khác tiếp nhận (HTTP 409; hai bác sĩ gọi cùng một bệnh nhân, hoặc lượt khám đã do bác sĩ khác khám) |
| ENCOUNTER_NOT_WAITING | ENC_007 | Lượt khám này không còn ở trạng thái chờ khám (HTTP 409; gọi một lượt không ở trạng thái chờ) |
| DOCTOR_ALREADY_EXAMINING | ENC_008 | Bạn đang khám một bệnh nhân khác. Vui lòng hoàn tất lượt khám đó trước khi gọi bệnh nhân mới (HTTP 409) |
| DOCTOR_PROFILE_MISSING | ENC_009 | Tài khoản chưa có hồ sơ nhân viên y tế nên chưa thể khám bệnh (HTTP 403) |
| ALLERGY_ALREADY_RECORDED | ENC_010 | Dị ứng với hoạt chất này đã được ghi nhận ở mức độ tương đương hoặc nặng hơn (HTTP 409; ghi mức nặng hơn thì được) |
| MEDICAL_HISTORY_ALREADY_RECORDED | ENC_011 | Bệnh này đã có trong tiền sử của bệnh nhân (HTTP 409; trùng mã ICD-10 hoặc tên, cùng đang mắc hoặc cùng ngày chẩn đoán) |
| HEALTH_RECORD_LOCKED | ENC_012 | Hồ sơ sức khỏe của bệnh nhân đang bị khóa nên không thể ghi hoặc sửa tiền sử (HTTP 409) |
| HEALTH_RECORD_ENTRY_NOT_FOUND | ENC_013 | Không tìm thấy mục này trong hồ sơ của bệnh nhân, hoặc mục đã ngưng áp dụng (HTTP 404; sửa tiền sử bệnh, ngưng dị ứng) |

## Clinical Consultation (`ClinicalErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ENCOUNTER_NOT_FOUND | CLI_001 | Không tìm thấy lượt khám (HTTP 404) |
| ENCOUNTER_ALREADY_FINALIZED | CLI_002 | Lượt khám đã hoàn tất và bị khóa (HTTP 403; mọi yêu cầu sửa hoặc xóa lượt khám đã khóa) |
| INVALID_ICD10_CODE | CLI_003 | Chẩn đoán phải được chọn từ danh mục ICD-10 chuẩn (HTTP 400; mã gửi lên không có trong danh mục hoặc đã ngừng dùng) |
| DOCTOR_NOT_ASSIGNED | CLI_004 | Bác sĩ không được phân công cho lượt khám này (HTTP 403) |
| DIAGNOSIS_REQUIRED | CLI_005 | Từ chối ký duyệt: Yêu cầu bắt buộc phải có Chẩn đoán ICD-10 và Kết luận điều trị (HTTP 422) |
| ENCOUNTER_NOT_IN_PROGRESS | CLI_006 | Chỉ thực hiện được khi lượt khám đang ở trạng thái Đang khám (HTTP 409; gồm ký duyệt hoặc lưu thông tin khám) |
| SYMPTOMS_REQUIRED | CLI_007 | Từ chối ký duyệt: Cần mô tả triệu chứng lâm sàng trước khi ký duyệt (HTTP 422) |
| PARACLINICAL_NOT_COMPLETED | CLI_008 | Không thể hoàn tất khám khi chỉ định cận lâm sàng chưa có kết quả (HTTP 409) |
| PRESCRIPTION_DRAFT_PENDING | CLI_009 | Không thể hoàn tất khám khi còn đơn thuốc đang soạn. Vui lòng khóa hoặc hủy đơn nháp trước khi ký duyệt. (HTTP 409) |
| ENCOUNTER_NOT_LOCKED | CLI_010 | Chỉ bổ sung phụ lục cho lượt khám đã hoàn tất và bị khóa (HTTP 409) |
| IDEMPOTENCY_KEY_INVALID | CLI_011 | Thiếu hoặc sai định dạng khóa chống gửi trùng (header `Idempotency-Key`, 16 đến 64 ký tự chữ, số, gạch ngang hoặc gạch dưới) (HTTP 400) |
| IDEMPOTENCY_KEY_REUSED | CLI_012 | Khóa chống gửi trùng này đã được dùng cho một phụ lục có nội dung khác (HTTP 422) |
| ENCOUNTER_STALE_DIAGNOSIS | CLI_013 | Chẩn đoán xác định đã được thay đổi ở phiên khác. Vui lòng tải lại phiếu khám trước khi ký duyệt. (HTTP 409) |

## Vital Signs Telemetry (`VitalSignErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| VITAL_SIGN_NOT_FOUND | VIT_001 | Không tìm thấy bản ghi sinh hiệu |
| PHYSIOLOGICAL_VALUE_OUT_OF_BOUNDS | VIT_002 | Value falls outside acceptable physiological limits. (HTTP 422, khi vi phạm kiểm tra trường dữ liệu thì HTTP 400 `SYS_002` kèm tên trường) |
| DEVICE_NOT_RECOGNIZED | VIT_003 | Thiết bị theo dõi chưa được ghép đôi hoặc không được nhận diện |
| SPO2_VALUE_INVALID | VIT_004 | Độ bão hòa oxy SpO2 phải nằm trong khoảng từ 0 đến 100 |
| BLOOD_PRESSURE_INVALID | VIT_005 | Huyết áp tâm thu phải lớn hơn huyết áp tâm trương |
| INPATIENT_NOT_FOUND | VIT_006 | Không tìm thấy hồ sơ nội trú (HTTP 404) |
| INPATIENT_NOT_UNDER_TREATMENT | VIT_007 | Chỉ ghi sinh hiệu cho bệnh án nội trú đang điều trị; hồ sơ đã xuất viện hoặc chưa tiếp nhận điều trị (HTTP 409) |
| MEASUREMENT_TIME_IN_FUTURE | VIT_008 | Thời điểm đo không được sau thời điểm hiện tại của hệ thống (HTTP 422) |
| NO_VITAL_VALUE | VIT_009 | Phiếu sinh hiệu phải có ít nhất một chỉ số đo được (HTTP 422) |
| VITAL_SIGN_ALREADY_VOIDED | VIT_010 | Phiếu sinh hiệu này đã được hủy trước đó (HTTP 409) |
| VITAL_SIGN_VOID_NOT_ALLOWED | VIT_011 | Chỉ được hủy phiếu sinh hiệu của bệnh án nội trú đang điều trị (HTTP 409) |

## Emergency Alert Engine (`AlertErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ALERT_NOT_FOUND | ALT_001 | Không tìm thấy cảnh báo y tế khẩn cấp (HTTP 404; cũng trả khi cảnh báo thuộc khoa mà người gọi không làm việc) |
| ALERT_ALREADY_ACKNOWLEDGED | ALT_002 | Cảnh báo khẩn cấp đã được tiếp nhận (chưa dùng: `POST /alerts/{id}/acknowledge` trả 200 kèm kết quả của người tiếp nhận trước) |
| ALERT_ALREADY_RESOLVED | ALT_003 | Cảnh báo khẩn cấp đã được đánh dấu xử lý xong |
| CRITICAL_LEVEL_INVALID | ALT_004 | Mức độ nghiêm trọng của cảnh báo khẩn cấp không hợp lệ |

## Appointment Booking (`AppointmentErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| APPOINTMENT_NOT_FOUND | APPT_001 | Không tìm thấy lịch hẹn |
| SLOT_UNAVAILABLE | APPT_002 | Khung giờ đã chọn đã kín lịch |
| BOOKING_WINDOW_INVALID | APPT_003 | Ngày hẹn nằm ngoài khoảng thời gian cho phép đặt lịch |
| APPOINTMENT_ALREADY_CHECKED_IN | APPT_004 | Bệnh nhân đã check-in cho lịch hẹn này |
| CHECK_IN_WINDOW_EXPIRED | APPT_005 | Đã quá thời gian cho phép check-in |
| CANCELLATION_DEADLINE_PASSED | APPT_006 | Đã quá hạn hủy lịch hẹn |
| PATIENT_DOUBLE_BOOKING | APPT_007 | Bệnh nhân đã có lịch hẹn trong khung giờ này |

## Transfer to Another Hospital (`TransferErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| TRANSFER_NOT_FOUND | TRF_001 | Không tìm thấy phiếu chuyển viện. (HTTP 404) |
| ISSUED_TRANSFER_EXISTS | TRF_002 | Đã có phiếu chuyển viện đang hiệu lực: {mã phiếu}. (HTTP 409) |
| TRANSFER_NOT_ISSUED | TRF_003 | Phiếu chuyển viện đã hủy hoặc bệnh nhân đã rời viện nên không thể thực hiện thao tác này. (HTTP 409) |
| ENCOUNTER_NOT_TRANSFERABLE | TRF_004 | Chỉ chuyển viện được cho lượt khám đang khám hoặc đang chờ kết quả cận lâm sàng. (HTTP 409) |
| TRANSFER_KEY_REUSED | TRF_005 | Khóa chống gửi trùng này đã được dùng cho một phiếu chuyển viện có nội dung khác. (HTTP 422) |
| TRANSFER_FORM_REQUIRED | TRF_006 | Không thể ký hoàn tất với kết quả chuyển viện. Vui lòng lập phiếu chuyển viện và xác nhận rời viện. (HTTP 422) |
| ISSUED_TRANSFER_PENDING | TRF_007 | Bệnh nhân còn phiếu chuyển viện đang hiệu lực. Vui lòng xác nhận rời viện hoặc hủy phiếu trước. (HTTP 409) |
| FINAL_CHECK_REQUIRED | TRF_008 | Chuyển viện cấp cứu phải có kết quả kiểm tra cuối và xác nhận phương tiện đủ thiết bị, thuốc cấp cứu. (HTTP 400) |
| EXAMINATION_INCOMPLETE | TRF_009 | Phiếu khám phải có triệu chứng lâm sàng và chẩn đoán ICD-10 trước khi lập phiếu chuyển viện. (HTTP 400) |
| INSURANCE_NOTICE_REQUIRED | TRF_010 | Phải xác nhận đã thông báo mức hưởng bảo hiểm y tế khi người bệnh tự yêu cầu chuyển viện. (HTTP 400) |

A transfer also answers with the clinical codes: `CLI_001` no such visit, `CLI_004` not the doctor of the visit,
`CLI_011` a missing or malformed `Idempotency-Key`. The sign-off and the admission of a visit answer `TRF_007` while a
form is in effect.

## Inpatient Admission (`InpatientErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ACTIVE_ADMISSION_EXISTS | INP_001 | Bệnh nhân đã có bệnh án nội trú đang hoạt động. Không được nhập viện đồng thời nhiều bệnh án. (HTTP 409) |
| TREATMENT_DEPARTMENT_INVALID | INP_002 | Khoa điều trị không tồn tại, đã ngừng hoạt động hoặc không nhận bệnh nhân nội trú. (HTTP 422) |
| ATTENDING_DOCTOR_INVALID | INP_003 | Bác sĩ phụ trách phải là bác sĩ đang hoạt động và thuộc khoa điều trị đã chọn. (HTTP 422) |
| ADMISSION_KEY_REUSED | INP_004 | Khóa chống gửi trùng này đã được dùng cho một yêu cầu nhập viện khác. (HTTP 422) |
| HEALTH_RECORD_LOCKED | INP_005 | Hồ sơ sức khỏe của bệnh nhân đã bị khóa nên chưa thể lập bệnh án nội trú. (HTTP 409) |
| INPATIENT_RECORD_NOT_FOUND | INP_006 | Không tìm thấy bệnh án nội trú. (HTTP 404) |
| INPATIENT_NOT_UNDER_TREATMENT | INP_007 | Bệnh án nội trú không ở trạng thái đang điều trị nên không thể thực hiện thao tác này. (HTTP 409) |
| NOT_ATTENDING_DOCTOR | INP_008 | Chỉ bác sĩ phụ trách của bệnh án mới được ghi nhận diễn biến điều trị hoặc hoàn tất xuất viện. (HTTP 403) |
| PROGRESS_NOTE_KEY_REUSED | INP_009 | Khóa chống gửi trùng này đã được dùng cho một diễn biến điều trị khác. (HTTP 422) |
| BED_NOT_FOUND | INP_010 | Không tìm thấy giường bệnh. (HTTP 404) |
| BED_DEPARTMENT_FORBIDDEN | INP_011 | Bạn không có quyền xem giường của khoa này. (HTTP 403) |
| BED_NOT_AVAILABLE | INP_012 | Giường vừa được người khác nhận hoặc không còn trống. Vui lòng chọn giường khác. (HTTP 409) |
| INPATIENT_NOT_WAITING_FOR_BED | INP_013 | Bệnh án nội trú không còn ở trạng thái chờ giường hoặc đã được xếp giường. (HTTP 409) |
| BED_OUTSIDE_TREATMENT_DEPARTMENT | INP_014 | Giường không thuộc khoa điều trị của bệnh án. (HTTP 422) |
| SOURCE_BED_NOT_LINKED | INP_015 | Giường hiện tại không còn gắn với bệnh nhân. Vui lòng tải lại dữ liệu. (HTTP 409) |
| BED_NOT_IN_MAINTENANCE | INP_016 | Giường không ở trạng thái bảo trì hoặc vẫn còn bệnh nhân nên không thể xác nhận sẵn sàng. (HTTP 409) |
| TRANSFER_TO_SAME_BED | INP_017 | Giường đích phải khác giường hiện tại của bệnh nhân. (HTTP 422) |

An admission also answers with the clinical codes: `CLI_001` no such visit, `CLI_004` not the examining doctor,
`CLI_006` the visit is not in progress, `CLI_007` and `CLI_005` the examination is incomplete, `CLI_008` and `CLI_009`
work is still open, `CLI_003` the ICD-10 code is not in the catalog, `CLI_011` a missing or malformed
`Idempotency-Key`.

## Prescription & Pharmacy (`PrescriptionErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| PRESCRIPTION_NOT_FOUND | RX_001 | Không tìm thấy đơn thuốc |
| DRUG_ALLERGY_CONTRAINDICATION | RX_002 | Phát hiện chống chỉ định do dị ứng thuốc của bệnh nhân |
| DRUG_INTERACTION_CONFLICT | RX_003 | Phát hiện tương tác thuốc nguy hiểm |
| DOSAGE_EXCEEDS_SAFE_LIMIT | RX_004 | Liều thuốc kê vượt ngưỡng an toàn lâm sàng |
| PRESCRIPTION_ALREADY_DISPENSED | RX_005 | Đơn thuốc đã được cấp phát và không thể thay đổi |
| ENCOUNTER_ALREADY_HAS_PRESCRIPTION | RX_006 | Lượt khám này đã có đơn thuốc. Mỗi lượt khám chỉ có một đơn thuốc hiệu lực. |
| PRESCRIPTION_LOCKED | RX_007 | Đơn thuốc đã khóa nên không thể sửa hoặc hủy. Nếu cần thay đổi, hãy tạo đơn thay thế. |
| PRESCRIPTION_NOT_DRAFT | RX_008 | Đơn thuốc này không còn ở trạng thái đang soạn. |
| EMPTY_PRESCRIPTION | RX_009 | Cần thêm ít nhất một dòng thuốc trước khi lưu đơn nháp. |
| MEDICATION_UNAVAILABLE | RX_010 | Thuốc đã chọn hiện không có trong danh mục thuốc của bệnh viện. |
| LINE_NOT_IN_PRESCRIPTION | RX_011 | Dòng thuốc không thuộc đơn thuốc này. |
| SAFETY_CHECK_NOT_FOUND | RX_012 | Chưa có kết quả kiểm tra an toàn cho đơn thuốc này. |
| JUSTIFICATION_REQUIRED | RX_013 | Đơn thuốc có cảnh báo lâm sàng. Vui lòng nhập lý do chuyên môn (tối thiểu 5 ký tự) để tiếp tục. |
| PRESCRIPTION_NOT_LOCKED | RX_014 | Chỉ có thể tạo đơn thay thế cho đơn thuốc đã khóa. |
| REPLACEMENT_ALREADY_EXISTS | RX_015 | Đơn thuốc này đã có đơn thay thế đang hiệu lực. |
| SAFETY_CHECK_OUTDATED | RX_016 | Đơn thuốc vừa được chỉnh sửa trong lúc kiểm tra an toàn. Vui lòng chạy lại kiểm tra an toàn. (HTTP 409) |
| IDEMPOTENCY_KEY_REUSED | RX_017 | Khóa chống gửi trùng (Idempotency-Key) này đã được dùng cho một yêu cầu đơn thuốc khác. (HTTP 422) |

## Paraclinical Orders & Results (`ParaclinicalErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ORDER_NOT_FOUND | CLS_001 | Không tìm thấy phiếu chỉ định cận lâm sàng của lượt khám này (HTTP 404) |
| OPEN_ORDER_EXISTS | CLS_002 | Lượt khám đang có phiếu chỉ định cận lâm sàng chưa xác nhận đã xem kết quả. Hãy chờ có kết quả và xác nhận đã xem trước khi chỉ định thêm (HTTP 409) |
| ENCOUNTER_NOT_IN_PROGRESS | CLS_003 | Chỉ chỉ định cận lâm sàng được cho lượt khám đang ở trạng thái Đang khám (HTTP 409) |
| SERVICE_NOT_AVAILABLE | CLS_004 | Có dịch vụ cận lâm sàng không tồn tại hoặc đã ngừng sử dụng (HTTP 422) |
| DETAIL_NOT_FOUND | CLS_005 | Không tìm thấy dịch vụ cận lâm sàng (HTTP 404) |
| TECHNICIAN_ONLY | CLS_006 | Chỉ Kỹ thuật viên CLS mới có quyền tiếp nhận dịch vụ (HTTP 403) |
| DETAIL_NOT_PENDING | CLS_007 | Dịch vụ không còn ở trạng thái chờ thực hiện nên không thể tiếp nhận (HTTP 409) |
| DETAIL_NOT_PROCESSING | CLS_008 | Chỉ nhập kết quả hoặc đính kèm tệp cho dịch vụ đang thực hiện (HTTP 409) |
| RESULT_REQUIRED | CLS_009 | Phải nhập ít nhất một kết quả định lượng hoặc kết luận mô tả trước khi lưu (HTTP 422) |
| DOCTOR_CANNOT_EDIT_RESULT | CLS_010 | Bác sĩ không được phép sửa kết quả do Kỹ thuật viên nhập (HTTP 403) |
| NOT_ASSIGNED_TECHNICIAN | CLS_011 | Dịch vụ này do kỹ thuật viên khác tiếp nhận (HTTP 403) |
| FILE_TYPE_NOT_SUPPORTED | CLS_012 | Định dạng tệp không được hỗ trợ. Chỉ nhận tệp PDF, JPEG, PNG và ảnh DICOM (HTTP 422) |
| FILE_TOO_LARGE | CLS_013 | Tệp vượt quá dung lượng tối đa cho phép {X} MB; {X} được điền theo loại tệp (HTTP 422) |
| ORDER_FILES_TOO_LARGE | CLS_014 | Tổng dung lượng các tệp của phiếu không được vượt quá {X} MB (HTTP 422) |
| FILE_NOT_UPLOADED | CLS_015 | Không tìm thấy tệp đã tải lên. Vui lòng tải lại tệp (HTTP 422) |
| FILE_KEY_INVALID | CLS_016 | Mã tệp tải lên không hợp lệ (HTTP 400) |
| FILE_CONTENT_MISMATCH | CLS_017 | Nội dung tệp không đúng với định dạng được khai báo; tệp bị xóa khỏi kho lưu trữ (HTTP 422) |
| ATTACHMENT_NOT_FOUND | CLS_018 | Không tìm thấy tệp đính kèm (HTTP 404) |
| TOO_MANY_FILES | CLS_019 | Mỗi dịch vụ chỉ được đính kèm tối đa 20 tệp (HTTP 422) |
| FILE_ALREADY_ATTACHED | CLS_020 | Tệp này đã được đính kèm (HTTP 409) |
| RESULT_TECHNICIAN_ONLY | CLS_021 | Chỉ Kỹ thuật viên CLS mới được nhập kết quả và tải tệp lên (HTTP 403) |
| IDEMPOTENCY_KEY_REUSED | CLS_022 | Khóa Idempotency-Key này đã được dùng cho một yêu cầu chỉ định khác (HTTP 422) |
| ORDER_NOT_COMPLETED | CLS_023 | Phiếu chỉ định chưa có đủ kết quả nên chưa thể xác nhận đã xem kết quả (HTTP 409) |

## Reports & Statistics (`ReportErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| START_AFTER_END | RPT_001 | Start date cannot exceed end date. (HTTP 400; UC-REPORT-01A) |
| END_IN_FUTURE | RPT_002 | End date cannot be later than today. (HTTP 400; UC-REPORT-01A) |
| DEPARTMENT_INVALID | RPT_003 | Khoa không tồn tại hoặc không phải khoa điều trị nội trú. Vui lòng chọn lại khoa hoặc chọn ALL. (HTTP 400; UC-REPORT-01B) |
| INVALID_FILTER | RPT_004 | Tiêu chí thống kê không hợp lệ (HTTP 400; UC-REPORT-02: top khác 10/50 hoặc giới tính ngoài MALE/FEMALE/OTHER) |
| INVALID_PATIENT_CODE | RPT_005 | Mã bệnh nhân không đúng định dạng BN-YY-xxxx (HTTP 400; UC-REPORT-03) |
| HEALTH_RECORD_NOT_FOUND | RPT_006 | Không tìm thấy hồ sơ sức khỏe của bệnh nhân này (HTTP 404; UC-REPORT-03) |
| NO_VITAL_DATA | RPT_007 | Bệnh nhân chưa có dữ liệu dấu hiệu sinh tồn để phân tích (HTTP 404; UC-REPORT-03) |
| PATIENT_ACCESS_DENIED | RPT_008 | Bạn chưa từng khám hoặc điều trị bệnh nhân này nên không được xem diễn tiến sinh hiệu (HTTP 403; UC-REPORT-03) |
| (bỏ) | RPT_009 | Không còn dùng: nhật ký chỉ dành cho Admin nên không còn phạm vi theo khoa; vai trò khác nhận 403 chung |
| AUDIT_LOG_NOT_FOUND | RPT_010 | Không tìm thấy bản ghi nhật ký này (HTTP 404; UC-REPORT-05) |
| EXPORT_FORBIDDEN | RPT_011 | Vai trò này không được xuất báo cáo đó (HTTP 403) |
| REPORT_UNKNOWN | RPT_012 | Mã báo cáo không tồn tại (HTTP 404) |
| EXPORT_FAILED | RPT_013 | Không tạo được tệp báo cáo; không có tệp nào được gửi, lần xuất được ghi nhận là FAILED (HTTP 500) |
| INVALID_REPORT_MONTH | RPT_014 | Tháng đánh giá không đúng định dạng YYYY-MM, ở tương lai, bị lặp hoặc quá 3 tháng (HTTP 400; UC-REPORT-07) |
| AI_REPORT_COOLDOWN | RPT_015 | Báo cáo AI tháng này vừa được kích hoạt trong 15 phút qua; vui lòng chờ trước khi kích hoạt lại (HTTP 429; UC-REPORT-07) |
| EXTRACT_UNAUTHORIZED | RPT_016 | Thiếu hoặc sai token trích xuất dữ liệu analytics cho data lake (HTTP 401; UC-REPORT-07) |
| AI_REPORT_CONFIG_INVALID | RPT_017 | Tùy chọn báo cáo AI không hợp lệ: số tháng phải 1-12, số bệnh phải 1-15 (HTTP 400; UC-REPORT-07) |
| AI_RECIPIENT_INVALID | RPT_018 | Đích nhận báo cáo AI không hợp lệ với kênh đã chọn (HTTP 400; UC-REPORT-07) |
| AI_RECIPIENT_DUPLICATE | RPT_019 | Đích nhận này đã được cấu hình cho kênh đó (HTTP 409; UC-REPORT-07) |
| AI_RECIPIENT_NOT_FOUND | RPT_020 | Không tìm thấy đích nhận báo cáo AI (HTTP 404; UC-REPORT-07) |
| AI_REPORT_CALLBACK_UNAUTHORIZED | RPT_021 | Thiếu hoặc sai token callback của pipeline báo cáo AI (HTTP 401; UC-REPORT-07) |
| AI_REPORT_CALLBACK_INVALID | RPT_022 | Payload callback không hợp lệ: trạng thái phải VERIFIED/FAILED và tháng phải khớp (HTTP 400; UC-REPORT-07) |

## Department & Bed Configuration (`DEP_*`)

| Enum Name | Code | Message / Meaning |
| --- | --- | --- |
| DEPARTMENT_NOT_FOUND | DEP_001 | Không tìm thấy khoa/phòng (HTTP 404) |
| DEPARTMENT_CODE_EXISTS | DEP_002 | Mã khoa/phòng đã tồn tại trong hệ thống (HTTP 409) |
| DEPARTMENT_TYPE_INVALID | DEP_003 | Loại khoa/phòng không hợp lệ (HTTP 400) |
| DEPARTMENT_DELETE_HAS_DEPENDENCIES | DEP_004 | Không thể xóa khoa/phòng vì vẫn còn dữ liệu liên quan (nhân viên, giường bệnh, bệnh án, lượt khám/hàng chờ hoặc cảnh báo y tế) (HTTP 409) |
| DEPARTMENT_DEACTIVATE_HAS_ACTIVE_OPERATIONS | DEP_005 | Không thể ngừng hoạt động khoa/phòng khi vẫn còn bệnh nhân nội trú đang điều trị, giường đang sử dụng hoặc bệnh nhân đang chờ khám (HTTP 409) |
| DEPARTMENT_DISABLE_BEDS_HAS_EXISTING_BEDS | DEP_006 | Không thể tắt cấu hình giường bệnh vì khoa vẫn còn giường bệnh tồn tại hoặc bệnh án nội trú đang hoạt động (HTTP 409) |
| BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS | DEP_007 | Khoa/phòng này không được cấu hình cho phép quản lý giường bệnh (`has_beds = FALSE`) (HTTP 422) |
| BED_DEPARTMENT_INACTIVE | DEP_008 | Không thể thêm giường bệnh vào khoa/phòng đã ngừng hoạt động (HTTP 422) |
| BED_ID_EXISTS | DEP_009 | Mã giường bệnh đã tồn tại trong hệ thống (HTTP 409) |
