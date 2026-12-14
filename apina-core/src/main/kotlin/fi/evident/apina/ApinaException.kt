package fi.evident.apina

/**
 * Base class for exceptions representing an expected, user-actionable problem with the
 * input being translated (e.g. a naming conflict, a missing annotation) rather than a bug
 * in Apina itself.
 *
 * Callers such as the Gradle plugin and the CLI catch this type specifically so they can
 * report just [message] as a clean build failure, instead of letting a raw stack trace
 * leak through.
 */
open class ApinaException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
