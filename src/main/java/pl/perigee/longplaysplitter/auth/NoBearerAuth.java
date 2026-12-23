package pl.perigee.longplaysplitter.auth;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * Marks an endpoint (class or method) as exempt from Bearer-token enforcement.
 * The endpoint still passes through the HTTP-layer permission rules.
 */
@Retention(RUNTIME)
@Target({TYPE, METHOD})
public @interface NoBearerAuth {
}
