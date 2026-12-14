package fi.evident.apina.spring

import fi.evident.apina.ApinaException
import fi.evident.apina.java.model.EnumValue
import fi.evident.apina.java.model.JavaAnnotatedElement
import fi.evident.apina.java.model.JavaClass
import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.model.type.JavaType
import fi.evident.apina.java.model.type.TypeEnvironment
import fi.evident.apina.model.ApiDefinition
import fi.evident.apina.model.settings.BrandedPrimitiveType
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED_DISCRIMINATED_UNIONS
import fi.evident.apina.model.settings.NestedClassNameMode.UNQUALIFIED
import fi.evident.apina.model.settings.SerializationFramework
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import fi.evident.apina.spring.ApinaAnnotations.APINA_BLACK_BOX
import fi.evident.apina.spring.ApinaAnnotations.APINA_BRANDED_PRIMITIVE
import fi.evident.apina.spring.ApinaAnnotations.APINA_IGNORE_ENFORCED_FRAMEWORK
import fi.evident.apina.spring.ApinaAnnotations.APINA_IMPORT_FROM
import fi.evident.apina.spring.ApinaAnnotations.APINA_NAME
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmType
import kotlin.metadata.isNullable
import org.slf4j.LoggerFactory
import java.util.*
import kotlin.metadata.ClassName

/**
 * Translates Java types to model types.
 */
internal class TypeTranslator(
    private val settings: TranslationSettings,
    private val classes: JavaModel,
    private val api: ApiDefinition
) {

    private val jacksonTypeTranslator = JacksonTypeTranslator(this, classes, api)
    private val kotlinSerializationTypeTranslator = KotlinSerializationTypeTranslator(this, classes, api, settings)

    /**
     * Maps translated simple names back to their original types.
     * Needed to make sure that our mapping remains unique.
     */
    private val translatedNames = HashMap<String, JavaType.Basic>()

    fun translateType(
        javaType: JavaType,
        element: JavaAnnotatedElement,
        env: TypeEnvironment,
        unresolvedVariable: (String) -> ApiType = UNKNOWN_VARIABLE
    ): ApiType {
        val type = translateType(javaType, env, unresolvedVariable)
        return if (element.hasNullableAnnotation) type.nullable() else type
    }

    fun translateType(
        type: JavaType,
        env: TypeEnvironment,
        unresolvedVariable: (String) -> ApiType = UNKNOWN_VARIABLE
    ): ApiType = when (type) {
        is JavaType.Nullable ->
            translateType(type.type, env, unresolvedVariable).nullable()

        is JavaType.Basic ->
            translateBasicType(type, env)

        is JavaType.Parameterized ->
            translateParameterizedType(type, env, unresolvedVariable)

        is JavaType.Array ->
            ApiType.Array(translateType(type.elementType, env, unresolvedVariable))

        is JavaType.Variable ->
            env.lookup(type)?.let {
                check(it != type) { "Looking up type returned itself: $type in $env" }
                translateType(it, env, unresolvedVariable)
            } ?: unresolvedVariable(type.name)

        is JavaType.Wildcard ->
            type.lowerBound?.let { translateType(it, env, unresolvedVariable) }
                ?: type.upperBound?.let { translateType(it, env, unresolvedVariable) }
                ?: ApiType.Primitive.ANY

        is JavaType.InnerClass ->
            throw ApinaException("translating inner class types is not supported: $type. Consider making the class static.")
    }

    private fun translateBasicType(type: JavaType.Basic, env: TypeEnvironment): ApiType = when {
        classes.isInstanceOf<Collection<*>>(type) ->
            ApiType.Array(ApiType.Primitive.ANY)

        classes.isInstanceOf<Map<*, *>>(type) ->
            ApiType.Dictionary(ApiType.Primitive.ANY)

        type == JavaType.Basic(String::class.java) ->
            ApiType.Primitive.STRING

        classes.isIntegral(type) ->
            ApiType.Primitive.INTEGER

        classes.isNumber(type) ->
            ApiType.Primitive.FLOAT

        type == JavaType.Basic.BOOLEAN || type == JavaType.Basic(Boolean::class.javaObjectType) ->
            ApiType.Primitive.BOOLEAN

        type in OPTIONAL_INTEGRAL_TYPES ->
            ApiType.Nullable(ApiType.Primitive.INTEGER)

        type == OPTIONAL_DOUBLE ->
            ApiType.Nullable(ApiType.Primitive.FLOAT)

        type == JavaType.Basic(Any::class.java) ->
            ApiType.Primitive.ANY

        type.isVoid ->
            ApiType.Primitive.VOID

        else ->
            translateClassType(type, env)
    }

    private fun translateClassType(type: JavaType.Basic, env: TypeEnvironment): ApiType {
        val typeName = classNameForType(type)

        if (settings.isImportedOrBrandedType(typeName))
            return ApiType.BlackBox(typeName)

        val javaClass = classes.findClass(type.name)

        val importModule = javaClass?.findAnnotation(APINA_IMPORT_FROM)?.getRequiredAttribute<String>("value")
        if (importModule != null) {
            settings.addImport(importModule, listOf(typeName.name))
            return ApiType.BlackBox(typeName)
        }

        if (settings.isBlackBoxClass(type.name) || javaClass?.hasAnnotation(APINA_BLACK_BOX) == true) {
            log.debug("Translating {} as black box", type.name)

            api.addBlackBox(typeName)
            return ApiType.BlackBox(typeName)
        }

        val brandedPrimitive = javaClass?.findAnnotation(APINA_BRANDED_PRIMITIVE)
        if (brandedPrimitive != null) {
            val implementationType = ApiType.Primitive.valueOf(brandedPrimitive.getRequiredAttribute<EnumValue>("value").constant)
            settings.brandedPrimitiveTypes += BrandedPrimitiveType(typeName, implementationType)
            return ApiType.BlackBox(typeName)
        }

        if (javaClass == null)
            return ApiType.Class(typeName)

        val inlineType = javaClass.kotlinMetadata?.inlineClassUnderlyingType
        return when {
            inlineType != null ->
                translateInlineClass(typeName, inlineType, env)

            kotlinSerializationTypeTranslator.supports(javaClass) -> {
                checkEnforcedSerializationFramework(javaClass, SerializationFramework.KOTLINX_SERIALIZATION)
                kotlinSerializationTypeTranslator.translateClass(javaClass, typeName)
            }

            else -> {
                checkEnforcedSerializationFramework(javaClass, SerializationFramework.JACKSON)
                jacksonTypeTranslator.translateClass(javaClass, typeName)
            }
        }
    }

    /**
     * Enums are exempt from enforcement: kotlinx.serialization doesn't require
     * `@Serializable` on an enum to serialize it correctly, so an unannotated enum resolves
     * to [JacksonTypeTranslator] here even in an otherwise kotlinx.serialization-only
     * codebase, but both translators handle enums identically, so there's nothing to catch.
     */
    private fun checkEnforcedSerializationFramework(javaClass: JavaClass, actual: SerializationFramework) {
        val enforced = settings.enforcedSerializationFramework
        if (enforced != null && enforced != actual && !javaClass.isEnum && !javaClass.hasAnnotation(APINA_IGNORE_ENFORCED_FRAMEWORK))
            throw SerializationFrameworkMismatchException(javaClass.name, actual, enforced)
    }

    private fun translateInlineClass(type: ApiTypeName, inlineType: KmType, env: TypeEnvironment): ApiType {
        api.addTypeAlias(type, translateKotlinType(inlineType, env))
        return ApiType.BlackBox(type)
    }

    private fun translateParameterizedType(
        type: JavaType.Parameterized,
        env: TypeEnvironment,
        unresolvedVariable: (String) -> ApiType
    ): ApiType =
        translateParameterizedType(type.baseType, type.arguments.map { translateType(it, env, unresolvedVariable) }, env, unresolvedVariable)

    private fun translateParameterizedType(
        baseType: JavaType,
        arguments: List<ApiType>,
        env: TypeEnvironment,
        unresolvedVariable: (String) -> ApiType = UNKNOWN_VARIABLE
    ): ApiType =
        when {
            classes.isInstanceOf<Collection<*>>(baseType) && arguments.size == 1 ->
                ApiType.Array(arguments[0])

            classes.isInstanceOf<Map<*, *>>(baseType) && arguments.size == 2 && arguments[0] == ApiType.Primitive.STRING ->
                ApiType.Dictionary(arguments[1])

            classes.isInstanceOf<Optional<*>>(baseType) && arguments.size == 1 ->
                ApiType.Nullable(arguments[0])

            else -> {
                val base = translateType(baseType, env, unresolvedVariable)
                if (base is ApiType.Class && arguments.isNotEmpty())
                    base.copy(typeArguments = arguments)
                else
                    base
            }
        }

    fun classNameForType(type: JavaType.Basic): ApiTypeName {
        val translatedName = apinaNameOverride(type) ?: settings.nameTranslator.translateClassName(
            name = type.name,
            qualifyNestedClasses = settings.nestedClassNameMode == QUALIFIED
        )

        return registerTranslatedName(type, translatedName)
    }

    fun classNameForDiscriminatedUnionMember(unionType: ApiTypeName, unionJavaType: JavaType.Basic, memberType: JavaType.Basic): ApiTypeName {
        val translatedName = apinaNameOverride(memberType) ?: when (settings.nestedClassNameMode) {
            UNQUALIFIED -> settings.nameTranslator.translateClassName(memberType.name, qualifyNestedClasses = false)
            QUALIFIED -> settings.nameTranslator.translateClassName(memberType.name, qualifyNestedClasses = true)
            QUALIFIED_DISCRIMINATED_UNIONS -> {
                val simpleName = settings.nameTranslator.translateClassName(memberType.name, qualifyNestedClasses = false)
                if (memberType.isNestedIn(unionJavaType)) {
                    "${unionType.name}_${simpleName}"
                } else {
                    simpleName
                }
            }
        }

        return registerTranslatedName(memberType, translatedName)
    }

    private fun apinaNameOverride(type: JavaType.Basic): String? =
        classes.findClass(type.name)?.findAnnotation(APINA_NAME)?.getRequiredAttribute<String>("value")

    private fun JavaType.Basic.isNestedIn(parentType: JavaType.Basic) =
        name.startsWith(parentType.name + "$")

    private fun registerTranslatedName(type: JavaType.Basic, translatedName: String): ApiTypeName {
        val existingType = translatedNames.putIfAbsent(translatedName, type)
        if (existingType != null && type != existingType)
            throw DuplicateClassNameException(type.name, existingType.name)

        return ApiTypeName(translatedName)
    }

    fun translateKotlinType(
        type: KmType,
        env: TypeEnvironment,
        unresolvedVariable: (Int) -> ApiType = { ApiType.Primitive.ANY }
    ): ApiType {
        val classifier = type.classifier
        if (classifier is KmClassifier.TypeParameter && type.arguments.isEmpty()) {
            val resolved = env.lookup(classifier.id) ?: return unresolvedVariable(classifier.id)
            return translateType(resolved, env) { unresolvedVariable(classifier.id) }
        }

        val arguments =
            type.arguments.map { t ->
                t.type?.let {
                    val argType = translateKotlinType(it, env, unresolvedVariable)
                    if (it.isNullable) argType.nullable() else argType
                } ?: ApiType.Primitive.ANY
            }
        val baseType = when (classifier) {
            is KmClassifier.Class -> resolveJavaTypeForKotlinClassName(classifier.name)
            is KmClassifier.TypeAlias -> throw TypeTranslationException("can't resolve Java-types for type-alias: ${classifier.name}' in $type")
            is KmClassifier.TypeParameter -> env.lookup(classifier.id)
                ?: throw TypeTranslationException("can't resolve Java-types for type-parameter: '${classifier.id}' in ${type.classifier}")
        }

        return if (arguments.isEmpty()) {
            val baseType = baseType as? JavaType.Basic
                ?: throw TypeTranslationException("expected base type to be basic, but was $baseType")
            translateBasicType(baseType, env)
        } else
            translateParameterizedType(baseType, arguments, env)
    }

    fun resolveJavaTypeForKotlinClassName(name: ClassName): JavaType.Basic = when (name) {
        "kotlin/Boolean" -> JavaType.Basic.BOOLEAN
        "kotlin/Int" -> JavaType.Basic.INT
        "kotlin/Short" -> JavaType.Basic.SHORT
        "kotlin/Long" -> JavaType.Basic.LONG
        "kotlin/Float" -> JavaType.Basic.FLOAT
        "kotlin/Double" -> JavaType.Basic.DOUBLE
        "kotlin/Unit" -> JavaType.Basic.VOID
        "kotlin/String" -> JavaType.Basic(String::class.java)
        "kotlin/collections/List", "kotlin/collections/MutableList" -> JavaType.Basic(List::class.java)
        "kotlin/collections/Collection", "kotlin/collections/MutableCollection" -> JavaType.Basic(Collection::class.java)
        "kotlin/collections/Set", "kotlin/collections/MutableSet" -> JavaType.Basic(Set::class.java)
        "kotlin/collections/Map", "kotlin/collections/MutableMap" -> JavaType.Basic(Map::class.java)
        else -> JavaType.Basic(kotlinNameToJavaName(name))
    }

    fun unionTypeArgumentsForMember(unionClass: JavaClass, memberClass: JavaClass): List<ApiType> {
        val memberVariables = memberClass.schema.variables.map { it.name }.toSet()

        return unionClass.schema.variables.map { v ->
            if (v.name in memberVariables) ApiType.Variable(v.name) else ApiType.Primitive.ANY
        }
    }

    companion object {

        fun kotlinNameToJavaName(name: String) =
            name.replace('.', '$').replace('/', '.')

        private val log = LoggerFactory.getLogger(TypeTranslator::class.java)

        private val OPTIONAL_INTEGRAL_TYPES = listOf(JavaType.basic<OptionalInt>(), JavaType.basic<OptionalLong>())
        private val OPTIONAL_DOUBLE = JavaType.basic<OptionalDouble>()

        private val UNKNOWN_VARIABLE: (String) -> ApiType = { ApiType.Primitive.ANY }
    }
}
