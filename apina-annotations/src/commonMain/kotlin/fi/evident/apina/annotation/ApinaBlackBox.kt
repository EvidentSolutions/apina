package fi.evident.apina.annotation

/**
 * Marks a class as a black box: Apina will not inspect its structure and will instead
 * generate an opaque type for it on the client side.
 *
 * Equivalent to configuring `--black-box` for this class's name.
 */
@Target(AnnotationTarget.CLASS)
annotation class ApinaBlackBox
