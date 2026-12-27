package com.hpms.dto.request.account;

import com.hpms.validation.StrongPassword;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * What a patient supplies to open an account on their existing record: the code printed at the reception, and
 * two details only the patient (or the record) knows. The code is also the login name.
 */
public record RegisterPatientAccountRequest(
        @NotBlank(message = "Mã bệnh nhân không được để trống")
        @Size(max = 50, message = "Mã bệnh nhân tối đa 50 ký tự")
        String patientCode,

        @NotBlank(message = "Số CCCD không được để trống")
        @Pattern(regexp = "\\d{12}", message = "Số CCCD phải gồm đúng 12 chữ số")
        String citizenId,

        @NotNull(message = "Ngày sinh không được để trống")
        @Past(message = "Ngày sinh phải trước ngày hiện tại")
        LocalDate dateOfBirth,

        @NotBlank(message = "Mật khẩu không được để trống")
        @StrongPassword
        String password,

        @NotNull(message = "Bạn cần đồng ý điều khoản lưu trữ và xử lý dữ liệu sức khỏe để đăng ký")
        @AssertTrue(message = "Bạn cần đồng ý điều khoản lưu trữ và xử lý dữ liệu sức khỏe để đăng ký")
        Boolean healthDataConsent
) {

    /** Keeps the identity number and the password out of accidental logging. */
    @Override
    public String toString() {
        return "RegisterPatientAccountRequest[patientCode=" + patientCode + "]";
    }
}
