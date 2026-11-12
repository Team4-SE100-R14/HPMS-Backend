package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuditJsonTest {

    @Test
    @DisplayName("Should build objects of strings, booleans, arrays and nested objects")
    void buildsObjects() {
        String json = AuditJson.object()
                .put("role", "DOCTOR")
                .put("locked", true)
                .put("departments", List.of("DEP_A", "DEP_B"))
                .nested("name", AuditJson.object().put("from", "An").put("to", "Binh"))
                .build();

        assertThat(json).isEqualTo(
                "{\"role\":\"DOCTOR\",\"locked\":true,\"departments\":[\"DEP_A\",\"DEP_B\"],"
                        + "\"name\":{\"from\":\"An\",\"to\":\"Binh\"}}");
    }

    @Test
    @DisplayName("Should record before and after values, and a flag that hides the value")
    void recordsChanges() {
        assertThat(AuditJson.object().change("fullName", "An", "Binh").build())
                .isEqualTo("{\"fullName\":{\"from\":\"An\",\"to\":\"Binh\"}}");
        assertThat(AuditJson.object().changed("phoneNumber").build())
                .isEqualTo("{\"phoneNumber\":{\"changed\":true}}");
        assertThat(AuditJson.object().put("note", (String) null).build()).isEqualTo("{\"note\":null}");
    }

    @Test
    @DisplayName("Should escape quotes, backslashes and control characters so user text cannot break out")
    void escapesUserText() {
        String json = AuditJson.object().put("reason", "say \"hi\" \\ then\nnew\tline\u0001").build();

        assertThat(json).isEqualTo("{\"reason\":\"say \\\"hi\\\" \\\\ then\\nnew\\tline\\u0001\"}");
    }

    @Test
    @DisplayName("Should neutralise text that tries to inject extra JSON members")
    void cannotInjectMembers() {
        String json = AuditJson.object().put("reason", "x\",\"admin\":true,\"y\":\"").build();

        assertThat(json).isEqualTo("{\"reason\":\"x\\\",\\\"admin\\\":true,\\\"y\\\":\\\"\"}");
    }

    @Test
    @DisplayName("Should keep non-ASCII text such as Vietnamese as it is")
    void keepsUnicode() {
        assertThat(AuditJson.object().put("reason", "Nghỉ việc").build()).isEqualTo("{\"reason\":\"Nghỉ việc\"}");
    }

    @Test
    @DisplayName("Should know when nothing was added")
    void reportsEmpty() {
        AuditJson json = AuditJson.object();
        assertThat(json.isEmpty()).isTrue();
        assertThat(json.build()).isEqualTo("{}");

        json.put("a", true);
        assertThat(json.isEmpty()).isFalse();
    }
}
