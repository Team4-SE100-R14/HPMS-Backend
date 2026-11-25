package com.hpms.controller.common;

import com.hpms.constant.AuthConstants;
import com.hpms.service.encounter.Caller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallerArgumentResolverTest {

    private final CallerArgumentResolver resolver = new CallerArgumentResolver();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static Jwt token(String role, List<String> departments) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none").subject("usr_1")
                .issuedAt(Instant.parse("2026-11-17T01:00:00Z")).expiresAt(Instant.parse("2026-11-17T01:15:00Z"))
                .claim(AuthConstants.CLAIM_ROLE, role);
        if (departments != null) {
            builder.claim(AuthConstants.CLAIM_DEPARTMENT_IDS, departments);
        }
        return builder.build();
    }

    private static MethodParameter parameterOf(Class<?> type) throws NoSuchMethodException {
        Method method = Probe.class.getDeclaredMethod(type == Caller.class ? "withCaller" : "withString", type);
        return new MethodParameter(method, 0);
    }

    @SuppressWarnings("unused")
    private static final class Probe {
        void withCaller(Caller caller) {
        }

        void withString(String text) {
        }
    }

    @Test
    @DisplayName("Only a Caller parameter is resolved here")
    void supportsOnlyACaller() throws Exception {
        assertThat(resolver.supportsParameter(parameterOf(Caller.class))).isTrue();
        assertThat(resolver.supportsParameter(parameterOf(String.class))).isFalse();
    }

    @Test
    @DisplayName("The caller is the subject, the role and the departments of the access token")
    void readsTheClaims() {
        Caller caller = CallerArgumentResolver.callerFrom(token("NURSE", List.of("DEP_EMERGENCY")));

        assertThat(caller.userId()).isEqualTo("usr_1");
        assertThat(caller.role()).isEqualTo("NURSE");
        assertThat(caller.departmentCodes()).containsExactly("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("A token without a department claim, like a receptionist's, gives no departments")
    void noDepartmentClaim() {
        Caller caller = CallerArgumentResolver.callerFrom(token("RECEPTIONIST", null));

        assertThat(caller.role()).isEqualTo("RECEPTIONIST");
        assertThat(caller.departmentCodes()).isEmpty();
    }

    @Test
    @DisplayName("The argument is resolved from the token of the current request")
    void resolvesFromTheSecurityContext() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token("DOCTOR",
                List.of("DEP_OUTPATIENT"))));

        Object resolved = resolver.resolveArgument(parameterOf(Caller.class), null, null, null);

        assertThat(resolved).isEqualTo(new Caller("usr_1", "DOCTOR", List.of("DEP_OUTPATIENT")));
    }

    @Test
    @DisplayName("A request without an access token cannot have a caller, which is a mistake in the security rules, not a client error")
    void noTokenNoCaller() {
        assertThatThrownBy(() -> resolver.resolveArgument(null, null, null, null))
                .isInstanceOf(IllegalStateException.class);
    }
}
