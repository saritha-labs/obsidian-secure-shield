package com.obsidiansecureshield.domain;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Data classification marker for personally identifiable information.
 * Fields marked with it must be encrypted at rest and masked in API responses
 * and logs. The test suite uses reflection to check the classification rules.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface Pii {
    String value() default "";
}
