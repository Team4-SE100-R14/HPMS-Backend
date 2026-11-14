package com.hpms.support;

import com.hpms.config.JsonAuthErrorHandler;
import com.hpms.config.SecurityConfig;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A controller slice test: Spring MVC and the real security rules ({@link SecurityConfig}), with the controller's
 * services replaced by {@code @MockitoBean}s. It checks what belongs to the web layer, that is routing, status codes,
 * JSON in and out, {@code @Valid} constraints and who may call what, and none of the business rules, which the
 * service and integration tests cover.
 *
 * <p>No database, no Redis and no Docker: the application's own {@code @Configuration} classes are not loaded.
 * Authenticate a request with the helpers in {@link TestTokens}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@WebMvcTest
@Import({SecurityConfig.class, JsonAuthErrorHandler.class, SliceSecurityTestConfig.class})
public @interface ControllerSliceTest {

    /** The controller under test. */
    @AliasFor(annotation = WebMvcTest.class, attribute = "controllers")
    Class<?>[] value();
}
