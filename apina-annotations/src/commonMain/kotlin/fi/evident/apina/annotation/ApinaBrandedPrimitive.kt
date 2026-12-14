package fi.evident.apina.annotation

/**
 * Marks a class as a branded primitive: instead of generating a plain type alias for its
 * implementation type, Apina generates a nominally distinct branded type, backed by the
 * given primitive type.
 *
 * The implementation type must be given explicitly: branded primitives are often paired
 * with custom (de)serializers on the backend, so Apina cannot safely infer their wire
 * representation from the class's structure.
 *
 * Equivalent to configuring `--branded-primitive-types` for this class's generated name.
 */
@Target(AnnotationTarget.CLASS)
annotation class ApinaBrandedPrimitive(
    /**
     * The primitive type that backs this branded type on the client side.
     */
    val value: ApinaPrimitiveType
)
