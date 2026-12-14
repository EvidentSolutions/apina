package fi.evident.apina.annotation

/**
 * Excludes a controller, or a single endpoint method of an otherwise processed controller,
 * from client generation.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
annotation class ApinaIgnore
