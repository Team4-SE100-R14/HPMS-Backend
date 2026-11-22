package com.hpms.service.storage;

import com.hpms.config.StorageProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ObjectKeyPolicyTest {

    private static ObjectKeyPolicy policy(String prefix) {
        return new ObjectKeyPolicy(new StorageProperties("s3", "bucket", "ap-southeast-2", prefix, Duration.ofMinutes(5)));
    }

    @Test
    @DisplayName("A new key should sit under the environment prefix, the area and the owner, with a random name")
    void newKeyShape() {
        ObjectKeyPolicy policy = policy("dev");

        String key = policy.newKey("paraclinical", "CTCLS-26-0001", "pdf");

        assertThat(key).startsWith("dev/paraclinical/CTCLS-26-0001/").endsWith(".pdf");
        assertThat(policy.owns(key, "paraclinical", "CTCLS-26-0001")).isTrue();
        assertThat(policy.newKey("paraclinical", "CTCLS-26-0001", "pdf")).isNotEqualTo(key);
    }

    @Test
    @DisplayName("Slashes around the configured prefix should be ignored")
    void prefixIsNormalised() {
        assertThat(policy("/dev/").newKey("a", "b", "png")).startsWith("dev/a/b/");
    }

    @Test
    @DisplayName("A key of another environment, another owner, another area or a climbing path should not be owned")
    void foreignKeysAreRefused() {
        ObjectKeyPolicy dev = policy("dev");
        String file = UUID.randomUUID() + ".pdf";

        assertThat(dev.owns("prod/paraclinical/CTCLS-26-0001/" + file, "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns("dev/paraclinical/CTCLS-26-0002/" + file, "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns("dev/other/CTCLS-26-0001/" + file, "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns("dev/paraclinical/CTCLS-26-0001/../CTCLS-26-0002/" + file, "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns("dev/paraclinical/CTCLS-26-0001/" + file + "/x", "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns("dev/paraclinical/CTCLS-26-0001/secret.pdf", "paraclinical", "CTCLS-26-0001")).isFalse();
        assertThat(dev.owns(null, "paraclinical", "CTCLS-26-0001")).isFalse();
    }

    @Test
    @DisplayName("A missing or unsafe prefix should stop the application from starting")
    void badPrefixFailsFast() {
        assertThatThrownBy(() -> policy("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> policy(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> policy("dev/../prod")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> policy("dev prod")).isInstanceOf(IllegalStateException.class);
    }
}
