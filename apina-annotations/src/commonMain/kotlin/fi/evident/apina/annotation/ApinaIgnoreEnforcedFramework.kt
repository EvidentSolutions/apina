package fi.evident.apina.annotation

/**
 * Exempts a class from Apina's enforced-serialization-framework check.
 *
 * That check, enabled by configuring an enforced framework (e.g. kotlinx.serialization or
 * Jackson), fails the build for any class that would be translated using a different
 * framework &mdash; typically because a class meant to use the enforced framework forgot the
 * annotation that would mark it as such (e.g. `@Serializable`). Apply this annotation
 * to a class that legitimately needs to use a different framework than the one enforced
 * project-wide.
 */
@Target(AnnotationTarget.CLASS)
annotation class ApinaIgnoreEnforcedFramework
