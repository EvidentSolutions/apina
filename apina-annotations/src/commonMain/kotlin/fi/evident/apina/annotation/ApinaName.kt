package fi.evident.apina.annotation

/**
 * Overrides the name Apina would otherwise generate for this class on the client side.
 */
@Target(AnnotationTarget.CLASS)
annotation class ApinaName(val value: String)
