package fi.evident.apina.spring

import fi.evident.apina.annotation.ApinaBlackBox
import fi.evident.apina.annotation.ApinaBrandedPrimitive
import fi.evident.apina.annotation.ApinaIgnore
import fi.evident.apina.annotation.ApinaIgnoreEnforcedFramework
import fi.evident.apina.annotation.ApinaImportFrom
import fi.evident.apina.annotation.ApinaName
import fi.evident.apina.annotation.ApinaUrlOnly
import fi.evident.apina.java.model.type.JavaType

/**
 * Annotations defined by `apina-annotations` that Apina recognizes by name.
 *
 * Referencing the actual annotation classes (available at compile time only, via a
 * `compileOnly` dependency) keeps these constants rename-safe, without forcing a runtime
 * dependency on `apina-annotations` for users who configure Apina some other way.
 */
object ApinaAnnotations {
    val APINA_BLACK_BOX = JavaType.basic<ApinaBlackBox>()
    val APINA_IGNORE = JavaType.basic<ApinaIgnore>()
    val APINA_URL_ONLY = JavaType.basic<ApinaUrlOnly>()
    val APINA_NAME = JavaType.basic<ApinaName>()
    val APINA_IMPORT_FROM = JavaType.basic<ApinaImportFrom>()
    val APINA_BRANDED_PRIMITIVE = JavaType.basic<ApinaBrandedPrimitive>()
    val APINA_IGNORE_ENFORCED_FRAMEWORK = JavaType.basic<ApinaIgnoreEnforcedFramework>()
}
