package com.hpms.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A transfer form must carry what its urgency and its reason ask for. Each missing part is reported on its own field,
 * so the screen can point at it.
 */
@Documented
@Constraint(validatedBy = ConsistentTransferValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ConsistentTransfer {

    String message() default "Phiếu chuyển viện chưa đủ thông tin";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
