package fi.evident.apina.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class as a black box: Apina will not inspect its structure and will instead
 * generate an opaque type for it on the client side.
 * <p>
 * Equivalent to configuring {@code --black-box} for this class's name.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ApinaBlackBox {
}
