package com.hpms.service.encounter;

import java.util.Collection;

/**
 * Who is reading a queue: the user, their role and the departments of their token ({@code khoaPhongIds}).
 */
public record QueueViewer(String userId, String role, Collection<String> departmentIds) {
}
