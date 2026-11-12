package com.hpms.dto.request.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Step-1 login payload. {@code identifier} is the username, the staff code or the patient code
 * ({@code username} is accepted as an alias in JSON). Password complexity is enforced at
 * registration/change time, not here.
 */
public record LoginRequest(
        @JsonAlias("username")
        @NotBlank(message = "Tên đăng nhập hoặc mã định danh không được để trống")
        @Size(max = 50, message = "Tên đăng nhập hoặc mã định danh tối đa 50 ký tự")
        String identifier,

        @NotBlank(message = "Mật khẩu không được để trống")
        @Size(max = 128, message = "Mật khẩu tối đa 128 ký tự")
        String password
) {

    /** Keeps credentials out of accidental logging. */
    @Override
    public String toString() {
        return "LoginRequest[identifier=" + identifier + ", password=***]";
    }
}
