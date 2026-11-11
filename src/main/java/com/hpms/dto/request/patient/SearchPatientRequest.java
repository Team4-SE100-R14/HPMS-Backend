package com.hpms.dto.request.patient;

import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * One way of looking a patient up: the 12-digit citizen ID, the 10-digit phone number, or the full name together
 * with the date of birth. Sent in the body, not in the URL, so identifiers stay out of access logs.
 * Blank values count as not supplied.
 */
public record SearchPatientRequest(
        @Pattern(regexp = "^(\\d{12})?$", message = "Số CCCD phải gồm đúng 12 chữ số")
        String citizenId,

        @Pattern(regexp = "^(0\\d{9})?$", message = "Số điện thoại phải gồm 10 chữ số và bắt đầu bằng 0")
        String phoneNumber,

        @Size(max = 100, message = "Họ tên tối đa 100 ký tự")
        String fullName,

        @Past(message = "Ngày sinh phải trước ngày hiện tại")
        LocalDate dateOfBirth
) {
}
