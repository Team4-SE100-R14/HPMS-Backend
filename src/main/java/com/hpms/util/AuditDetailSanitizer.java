package com.hpms.util;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Makes the stored {@code change_diff} of an audit entry safe to show (UC-REPORT-05): the writers are meant to keep
 * secrets out, and this is the second line. A value under a key that names a secret or an identity number is
 * replaced (this covers phone, email, address, name and birth date), and so is any run of 9 to 12 digits in a text
 * (a national ID number or a phone number).
 */
public final class AuditDetailSanitizer {

    public static final String MASK = "***";

    private static final Pattern SECRET_KEY =
            Pattern.compile("(?i).*(password|passwd|secret|token|otp|citizen|cccd|hash|apikey|api_key"
                    + "|phone|mobile|email|address|fullname|full_name|dateofbirth|date_of_birth|dob).*");
    private static final Pattern ID_NUMBER = Pattern.compile("(?<!\\d)\\d{9,12}(?!\\d)");

    private AuditDetailSanitizer() {
    }

    /** @return the sanitised JSON, or null when {@code json} is null or not JSON (nothing is guessed) */
    public static JsonNode sanitize(ObjectMapper mapper, String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return clean(mapper, mapper.readTree(json));
        } catch (JacksonException notJson) {
            return null;
        }
    }

    private static JsonNode clean(ObjectMapper mapper, JsonNode node) {
        if (node.isObject()) {
            ObjectNode out = mapper.createObjectNode();
            for (Iterator<Map.Entry<String, JsonNode>> it = node.properties().iterator(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> field = it.next();
                out.set(field.getKey(), SECRET_KEY.matcher(field.getKey()).matches() && !field.getValue().isNull()
                        ? mapper.getNodeFactory().stringNode(MASK) : clean(mapper, field.getValue()));
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = mapper.createArrayNode();
            node.forEach(element -> out.add(clean(mapper, element)));
            return out;
        }
        if (node.isString()) {
            return mapper.getNodeFactory().stringNode(ID_NUMBER.matcher(node.asString()).replaceAll(MASK));
        }
        return node;
    }
}
