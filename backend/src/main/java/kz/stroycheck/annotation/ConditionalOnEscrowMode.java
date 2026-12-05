package kz.stroycheck.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * Loads the annotated bean only when {@code stroycheck.payments.mode=ESCROW}.
 * Used for Kaspi invoice / webhook infrastructure that is switched off in DIRECT mode.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnProperty(name = "stroycheck.payments.mode", havingValue = "ESCROW")
public @interface ConditionalOnEscrowMode {}
