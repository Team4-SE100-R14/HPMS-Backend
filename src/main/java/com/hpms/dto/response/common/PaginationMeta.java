package com.hpms.dto.response.common;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Standard uniform pagination metadata for HPMS paginated responses.
 * Placed at the root level of {@link BaseResponse} alongside {@code data}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaginationMeta(
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious
) {

    public static PaginationMeta of(int page, int size, long totalElements) {
        int totalPages = size > 0 ? (int) Math.ceil((double) totalElements / size) : 0;
        boolean hasNext = page + 1 < totalPages;
        boolean hasPrevious = page > 0;
        return new PaginationMeta(page, size, totalElements, totalPages, hasNext, hasPrevious);
    }

    public static PaginationMeta of(int page, int size, long totalElements, int totalPages, boolean hasNext, boolean hasPrevious) {
        return new PaginationMeta(page, size, totalElements, totalPages, hasNext, hasPrevious);
    }
}

