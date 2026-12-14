package fi.evident.apina.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Exempts a class from Apina's enforced-serialization-framework check.
 * <p>
 * That check, enabled by configuring an enforced framework (e.g. kotlinx.serialization or
 * Jackson), fails the build for any class that would be translated using a different
 * framework &mdash; typically because a class meant to use the enforced framework forgot the
 * annotation that would mark it as such (e.g. {@code @Serializable}). Apply this annotation
 * to a class that legitimately needs to use a different framework than the one enforced
 * project-wide.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ApinaIgnoreEnforcedFramework {
}
