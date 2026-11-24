package com.hpms.service.encounter;

import java.util.Collection;

/**
 * Who is making a request, as the services of a visit need to know it: the user, their role and the departments of
 * their token ({@code khoaPhongIds}). Services take this instead of the token, so they know nothing of Spring
 * Security and a test can build one directly.
 */
public record Caller(String userId, String role, Collection<String> departmentCodes) {
}
