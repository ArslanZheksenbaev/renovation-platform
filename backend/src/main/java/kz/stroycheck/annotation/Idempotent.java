package kz.stroycheck.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method as idempotent.
 * If keyExpression is provided, it evaluates a SpEL expression to find the idempotency key.
 * If not provided, it falls back to reading the "Idempotency-Key" HTTP header.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

    /**
     * SpEL expression to evaluate the idempotency key from method arguments.
     * E.g., "#payload.kaspiInvoiceId()"
     */
    String keyExpression() default "";

    /**
     * Time to live for the idempotency key in seconds. Default is 24 hours (86400).
     */
    long ttlSeconds() default 86400;
}
