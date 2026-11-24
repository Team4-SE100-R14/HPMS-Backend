package com.hpms.controller.common;

import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** The check of {@code page} and {@code size} that every paged list endpoint makes, written once. */
public final class PageParams {

    private PageParams() {
    }

    /**
     * @param page zero-based page number
     * @param size page size, from 1 to {@code maxSize}
     * @throws AppException {@code SYS_006} (400) when either is out of range
     */
    public static Pageable validatedPageable(int page, int size, int maxSize) {
        if (page < 0 || size < 1 || size > maxSize) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + maxSize);
        }
        return PageRequest.of(page, size);
    }
}
