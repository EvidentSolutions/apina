package fi.evident.apina.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an endpoint method so that the generated client only builds the URL for calling
 * the endpoint, instead of generating code that performs the call.
 * <p>
 * Equivalent to configuring {@code --url-method} for this method.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ApinaUrlOnly {
}
