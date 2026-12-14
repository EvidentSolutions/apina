package fi.evident.apina.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class as a branded primitive: instead of generating a plain type alias for its
 * implementation type, Apina generates a nominally distinct branded type, backed by the
 * given primitive type.
 * <p>
 * The implementation type must be given explicitly: branded primitives are often paired
 * with custom (de)serializers on the backend, so Apina cannot safely infer their wire
 * representation from the class's structure.
 * <p>
 * Equivalent to configuring {@code --branded-primitive-types} for this class's generated name.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ApinaBrandedPrimitive {

    /**
     * The primitive type that backs this branded type on the client side.
     */
    ApinaPrimitiveType value();
}
