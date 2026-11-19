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
| RESOURCE_CONFLICT | SYS_007 | Dữ liệu xung đột hoặc đã tồn tại |
| UNAUTHORIZED | SYS_008 | Cần đăng nhập hoặc thông tin đăng nhập không hợp lệ |
| FORBIDDEN | SYS_009 | Bạn không có quyền thực hiện thao tác này |
| RATE_LIMIT_EXCEEDED | SYS_010 | Bạn gửi quá nhiều yêu cầu. Vui lòng thử lại sau. |
| MALFORMED_REQUEST | SYS_011 | Nội dung yêu cầu sai định dạng hoặc không đọc được |
| UNSUPPORTED_MEDIA_TYPE | SYS_012 | Định dạng nội dung không được hỗ trợ |

## Authentication & MFA (`AuthErrorCode`)

| Enum Name | Code | HTTP | Message |
|---|---|---|---|
| INVALID_CREDENTIALS | AUTH_001 | 401 | Thông tin đăng nhập không hợp lệ (cùng một thông báo cho sai mật khẩu và tên đăng nhập không tồn tại) |
| ACCOUNT_LOCKED | AUTH_002 | 423 | Tài khoản đang bị khóa tạm thời do nhập sai quá nhiều lần (sai 5 lần, khóa 15 phút) |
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
| PII_VALUE_NOT_SET | PAT_007 | Bệnh nhân chưa có giá trị cho thông tin này (HTTP 404; cũng trả khi mở xem đầy đủ dữ liệu của bệnh nhân tạm của Code Red chưa được bổ sung danh tính) |
| PII_DECRYPTION_FAILED | PAT_008 | Không thể hiển thị thông tin lúc này. Vui lòng thử lại sau hoặc liên hệ Quản trị viên (HTTP 500; cố ý để chung chung, nguyên nhân chỉ có trong log máy chủ và nhật ký kiểm toán) |
| INSURANCE_NUMBER_ALREADY_EXISTS | PAT_009 | Số thẻ BHYT đã được sử dụng cho bệnh nhân khác (HTTP 409) |
| SEARCH_CRITERIA_INVALID | PAT_010 | Chỉ tìm theo một trong các tiêu chí: số CCCD, số điện thoại, hoặc họ tên kèm ngày sinh (HTTP 400) |
| REGISTRATION_BUSY | PAT_011 | Hệ thống đang bận do nhiều lượt đăng ký cùng lúc. Vui lòng thử lại sau ít phút (HTTP 503; đã thử 3 lần) |
| INVALID_BLOOD_TYPE | PAT_012 | Nhóm máu không hợp lệ (dự kiến, chưa có trong code) |

## Visit Reception & Queue (`EncounterErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| OPEN_ENCOUNTER_EXISTS | ENC_001 | Bệnh nhân đã có một lượt khám đang chờ hoặc đang thực hiện. Vui lòng hoàn tất lượt khám đó trước (HTTP 409; tiếp nhận, UC-ADM-03) |
| HEALTH_RECORD_MISSING | ENC_002 | Bệnh nhân chưa có hồ sơ sức khỏe nên chưa thể tiếp nhận. Vui lòng liên hệ Quản trị viên (HTTP 409) |
| QUEUE_DEPARTMENT_UNAVAILABLE | ENC_003 | Khoa tiếp nhận hiện không khả dụng. Vui lòng liên hệ Quản trị viên (HTTP 503; khoa Cấp cứu hoặc Ngoại trú thiếu hoặc đã ngừng hoạt động) |
| QUEUE_BUSY | ENC_004 | Hệ thống đang bận do nhiều lượt tiếp nhận cùng lúc. Vui lòng thử lại sau ít phút (HTTP 503; đã thử 3 lần) |
| QUEUE_DEPARTMENT_FORBIDDEN | ENC_005 | Bạn không có quyền xem hàng đợi của khoa này (HTTP 403; điều dưỡng và bác sĩ chỉ xem hàng đợi của khoa mình) |
| CODE_RED_RATE_LIMITED | ENC_006 | Bạn đã kích hoạt Code Red quá nhiều lần trong thời gian ngắn. Vui lòng thử lại sau ít phút (HTTP 429; tối đa 5 lần mỗi 10 phút cho mỗi người dùng) |
| IDENTITY_ALREADY_COMPLETED | ENC_007 | Danh tính của bệnh nhân này đã được bổ sung trước đó (HTTP 409) |
| CODE_RED_VISIT_NOT_FOUND | ENC_008 | Không tìm thấy lượt khám Code Red (HTTP 404) |
| CODE_RED_FORBIDDEN | ENC_009 | Chỉ nhân viên tiếp đón hoặc điều dưỡng khoa Cấp cứu mới được kích hoạt Code Red (HTTP 403) |

## Clinical Consultation (`ClinicalErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ENCOUNTER_NOT_FOUND | CLI_001 | Không tìm thấy lượt khám |
| ENCOUNTER_ALREADY_FINALIZED | CLI_002 | Lượt khám đã hoàn tất và bị khóa |
| INVALID_ICD10_CODE | CLI_003 | Mã chẩn đoán ICD-10 không hợp lệ |
| DOCTOR_NOT_ASSIGNED | CLI_004 | Bác sĩ điều trị chưa được phân công cho lượt khám này |
| DIAGNOSIS_REQUIRED | CLI_005 | Cần có chẩn đoán lâm sàng trước khi đóng lượt khám |

## Vital Signs Telemetry (`VitalSignErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| VITAL_SIGN_NOT_FOUND | VIT_001 | Không tìm thấy bản ghi sinh hiệu |
| PHYSIOLOGICAL_VALUE_OUT_OF_BOUNDS | VIT_002 | Giá trị sinh lý nằm ngoài giới hạn có thể có ở người |
| DEVICE_NOT_RECOGNIZED | VIT_003 | Thiết bị theo dõi chưa được ghép đôi hoặc không được nhận diện |
| SPO2_VALUE_INVALID | VIT_004 | Độ bão hòa oxy SpO2 phải nằm trong khoảng từ 0 đến 100 |
| BLOOD_PRESSURE_INVALID | VIT_005 | Huyết áp tâm thu phải lớn hơn huyết áp tâm trương |

## Emergency Alert Engine (`AlertErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| ALERT_NOT_FOUND | ALT_001 | Không tìm thấy cảnh báo y tế khẩn cấp |
| ALERT_ALREADY_ACKNOWLEDGED | ALT_002 | Cảnh báo khẩn cấp đã được tiếp nhận |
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

## Prescription & Pharmacy (`PrescriptionErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| PRESCRIPTION_NOT_FOUND | RX_001 | Không tìm thấy đơn thuốc |
| DRUG_ALLERGY_CONTRAINDICATION | RX_002 | Phát hiện chống chỉ định do dị ứng thuốc của bệnh nhân |
| DRUG_INTERACTION_CONFLICT | RX_003 | Phát hiện tương tác thuốc nguy hiểm |
| DOSAGE_EXCEEDS_SAFE_LIMIT | RX_004 | Liều thuốc kê vượt ngưỡng an toàn lâm sàng |
| PRESCRIPTION_ALREADY_DISPENSED | RX_005 | Đơn thuốc đã được cấp phát và không thể thay đổi |

## Laboratory & Paraclinical (`LabErrorCode`)

| Enum Name | Code | Message |
|---|---|---|
| LAB_ORDER_NOT_FOUND | LAB_001 | Không tìm thấy phiếu chỉ định cận lâm sàng |
| LAB_ORDER_ALREADY_PROCESSED | LAB_002 | Phiếu chỉ định cận lâm sàng đã được xử lý |
| INVALID_TEST_PANEL | LAB_003 | Gói xét nghiệm không được nhận diện |
| LAB_RESULT_VALUE_INVALID | LAB_004 | Định dạng kết quả xét nghiệm không hợp lệ cho loại chỉ số này |
