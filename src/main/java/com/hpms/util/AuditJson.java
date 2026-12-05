package com.hpms.util;

import java.util.Collection;
import java.util.Iterator;

/**
 * Builds the small JSON objects stored in {@code system_audit_log.change_diff}. Every key and value is
 * escaped according to RFC 8259, so text typed by a user (an administrator's reason, a name) can never
 * break out of its string or produce invalid JSON.
 */
public final class AuditJson {

    private final StringBuilder json = new StringBuilder("{");
    private boolean empty = true;

    private AuditJson() {
    }

    public static AuditJson object() {
        return new AuditJson();
    }

    public AuditJson put(String key, String value) {
        return raw(key, value == null ? "null" : quote(value));
    }

    public AuditJson put(String key, boolean value) {
        return raw(key, Boolean.toString(value));
    }

    public AuditJson put(String key, int value) {
        return raw(key, Integer.toString(value));
    }

    /** {@code "key": ["a", "b"]} */
    public AuditJson put(String key, Collection<String> values) {
        StringBuilder array = new StringBuilder("[");
        for (Iterator<String> it = values.iterator(); it.hasNext(); ) {
            array.append(quote(it.next()));
            if (it.hasNext()) {
                array.append(',');
            }
        }
        return raw(key, array.append(']').toString());
    }

    /** {@code "key": { ...inner object... }} */
    public AuditJson nested(String key, AuditJson inner) {
        return raw(key, inner.build());
    }

    /** {@code "key": {"from": ..., "to": ...}}: the value before and after a change. */
    public AuditJson change(String key, String from, String to) {
        return raw(key, object().put("from", from).put("to", to).build());
    }

    /** {@code "key": {"changed": true}}: records that a value changed without recording the value itself. */
    public AuditJson changed(String key) {
        return raw(key, object().put("changed", true).build());
    }

    public boolean isEmpty() {
        return empty;
    }

    public String build() {
        return json + "}";
    }

    private AuditJson raw(String key, String jsonValue) {
        if (!empty) {
            json.append(',');
        }
        json.append(quote(key)).append(':').append(jsonValue);
        empty = false;
        return this;
    }

    static String quote(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append("\\u%04x".formatted((int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
