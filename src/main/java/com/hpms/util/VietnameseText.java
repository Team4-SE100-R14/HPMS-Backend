package com.hpms.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Text helpers for searching Vietnamese names the way a receptionist types them, without tone marks.
 */
public final class VietnameseText {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private VietnameseText() {
    }

    /**
     * Search form of a text: lower case, tone marks and other accents removed, {@code đ} written as {@code d},
     * runs of whitespace collapsed to one space and the ends trimmed. Input written with precomposed letters
     * (NFC) and with combining marks (NFD) gives the same result, so {@code Nguyễn Văn Đạt} becomes
     * {@code nguyen van dat}.
     *
     * @return {@code null} for {@code null}
     */
    public static String toSearchForm(String text) {
        if (text == null) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT).replace('đ', 'd');
        String withoutMarks = COMBINING_MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
        return WHITESPACE.matcher(withoutMarks).replaceAll(" ").strip();
    }
}
