package fi.evident.apina.annotation

/**
 * Marks an endpoint method so that the generated client only builds the URL for calling
 * the endpoint, instead of generating code that performs the call.
 *
 * Equivalent to configuring `--url-method` for this method.
 */
@Target(AnnotationTarget.FUNCTION)
annotation class ApinaUrlOnly
