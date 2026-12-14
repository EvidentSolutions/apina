@file:OptIn(ExperimentalSerializationApi::class)
@file:Suppress("PLUGIN_IS_NOT_ENABLED")

package fi.evident.apina.spring

import fi.evident.apina.annotation.ApinaIgnoreEnforcedFramework
import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.model.type.JavaType
import fi.evident.apina.java.model.type.TypeEnvironment
import fi.evident.apina.java.reader.TestClassMetadataLoader
import fi.evident.apina.model.ApiDefinition
import fi.evident.apina.model.ClassDefinition
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED_DISCRIMINATED_UNIONS
import fi.evident.apina.model.settings.NestedClassNameMode.UNQUALIFIED
import fi.evident.apina.model.settings.SerializationFramework
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import fi.evident.apina.spring.testclasses.ValueInteger
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.fail

class KotlinSerializationTypeTranslatorTest {

    private val api = ApiDefinition()
    private val settings = TranslationSettings()
    private val loader = TestClassMetadataLoader()
    private val model = JavaModel(loader)
    private val translator = TypeTranslator(settings, model, api)

    @Test
    fun `basic class definition`() {

        @Suppress("unused")
        @Serializable
        class Example(
            val normalProperty: String,
            @Transient val ignoredProperty: String = "",
            @SerialName("overriddenName") val propertyWithOverriddenName: String,
            val fieldWithDefaultWillBeNullable: Int = 42,
            @Required val requiredFieldWithDefaultWillNotBeNullable: Int = 42,
            val nullableParameter: Int? = null
        )

        val classDefinition = translateClass<Example>()

        assertHasProperties(
            classDefinition,
            "normalProperty" to ApiType.Primitive.STRING,
            "overriddenName" to ApiType.Primitive.STRING,
            "fieldWithDefaultWillBeNullable" to ApiType.Primitive.INTEGER.nullable(),
            "nullableParameter" to ApiType.Primitive.INTEGER.nullable(),
            "requiredFieldWithDefaultWillNotBeNullable" to ApiType.Primitive.INTEGER
        )
    }

    @Test
    fun `EncodeDefault marks a defaultable property as optional on input but required on output`() {

        @Suppress("unused")
        @Serializable
        class Example(
            val plainDefault: Int = 42,
            @EncodeDefault val alwaysEncodedDefault: Int = 42,
            @EncodeDefault(EncodeDefault.Mode.ALWAYS) val explicitlyAlwaysEncodedDefault: Int = 42,
            @EncodeDefault(EncodeDefault.Mode.NEVER) val neverEncodedDefault: Int = 42,
            @Required @EncodeDefault val requiredWinsOverEncodeDefault: Int = 42,
        )

        val classDefinition = translateClass<Example>()

        assertHasProperties(
            classDefinition,
            "plainDefault" to ApiType.Primitive.INTEGER.nullable(),
            "alwaysEncodedDefault" to ApiType.OptionalOnInput(ApiType.Primitive.INTEGER),
            "explicitlyAlwaysEncodedDefault" to ApiType.OptionalOnInput(ApiType.Primitive.INTEGER),
            "neverEncodedDefault" to ApiType.Primitive.INTEGER.nullable(),
            "requiredWinsOverEncodeDefault" to ApiType.Primitive.INTEGER,
        )
    }

    @Test
    fun `assumeEncodeDefaults setting treats unannotated defaults as encoded, but EncodeDefault NEVER still overrides it`() {
        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { assumeEncodeDefaults = true }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        @Suppress("unused")
        @Serializable
        class Example(
            val plainDefault: Int = 42,
            @EncodeDefault(EncodeDefault.Mode.NEVER) val neverEncodedDefault: Int = 42,
        )

        loader.loadClassesFromInheritanceTree<Example>()
        localTranslator.translateType(JavaType.basic<Example>(), MockAnnotatedElement(), TypeEnvironment.empty())

        val classDefinition = localApi.classDefinitions.find { it.type.name.startsWith("Example") }
            ?: fail("could not find class")

        assertHasProperties(
            classDefinition,
            "plainDefault" to ApiType.OptionalOnInput(ApiType.Primitive.INTEGER),
            "neverEncodedDefault" to ApiType.Primitive.INTEGER.nullable(),
        )
    }

    @Test
    fun `enforcing kotlinx-serialization throws when a Kotlin class without @Serializable falls back to Jackson`() {
        @Suppress("unused")
        class ForgotSerializable(val value: String)

        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { enforcedSerializationFramework = SerializationFramework.KOTLINX_SERIALIZATION }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        loader.loadClassesFromInheritanceTree<ForgotSerializable>()

        assertFailsWith<SerializationFrameworkMismatchException> {
            localTranslator.translateType(JavaType.basic<ForgotSerializable>(), MockAnnotatedElement(), TypeEnvironment.empty())
        }
    }

    @Test
    fun `enforcing Jackson throws when a class uses @Serializable`() {
        @Suppress("unused")
        @Serializable
        class AccidentallySerializable(val value: String)

        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { enforcedSerializationFramework = SerializationFramework.JACKSON }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        loader.loadClassesFromInheritanceTree<AccidentallySerializable>()

        assertFailsWith<SerializationFrameworkMismatchException> {
            localTranslator.translateType(JavaType.basic<AccidentallySerializable>(), MockAnnotatedElement(), TypeEnvironment.empty())
        }
    }

    @Test
    fun `no framework is enforced by default, so mismatched classes don't throw`() {
        @Suppress("unused")
        class ForgotSerializable(val value: String)

        loader.loadClassesFromInheritanceTree<ForgotSerializable>()

        // does not throw, since no framework is enforced
        translator.translateType(JavaType.basic<ForgotSerializable>(), MockAnnotatedElement(), TypeEnvironment.empty())
    }

    @Test
    fun `@ApinaIgnoreEnforcedFramework exempts a class from the enforced-framework check`() {
        @Suppress("unused")
        @ApinaIgnoreEnforcedFramework
        class IntentionallyJackson(val value: String)

        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { enforcedSerializationFramework = SerializationFramework.KOTLINX_SERIALIZATION }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        loader.loadClassesFromInheritanceTree<IntentionallyJackson>()

        // does not throw, since the class opts out via @ApinaIgnoreEnforcedFramework
        localTranslator.translateType(JavaType.basic<IntentionallyJackson>(), MockAnnotatedElement(), TypeEnvironment.empty())
    }

    @Test
    fun `enforcing kotlinx-serialization does not throw for an enum without @Serializable`() {
        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { enforcedSerializationFramework = SerializationFramework.KOTLINX_SERIALIZATION }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        loader.loadClassesFromInheritanceTree<UnannotatedEnum>()

        // does not throw: kotlinx.serialization doesn't need @Serializable on enums, and both
        // translators handle enums identically, so there's nothing to enforce here
        localTranslator.translateType(JavaType.basic<UnannotatedEnum>(), MockAnnotatedElement(), TypeEnvironment.empty())
    }

    @Test
    fun `enforcing Jackson does not throw for an enum annotated with @Serializable`() {
        val localApi = ApiDefinition()
        val localSettings = TranslationSettings().apply { enforcedSerializationFramework = SerializationFramework.JACKSON }
        val localTranslator = TypeTranslator(localSettings, model, localApi)

        loader.loadClassesFromInheritanceTree<AnnotatedEnum>()

        // does not throw, for the same reason: enums are exempt from enforcement either way
        localTranslator.translateType(JavaType.basic<AnnotatedEnum>(), MockAnnotatedElement(), TypeEnvironment.empty())
    }

    @Test
    fun `discriminated unions`() {
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithCustomDiscriminator>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithDefaultDiscriminator>()

        translator.translateType(
            JavaType.basic<KotlinSerializationDiscriminatedUnion>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        val definition =
            api.discriminatedUnionDefinitions.find { it.type.name == KotlinSerializationDiscriminatedUnion::class.simpleName }
                ?: fail("could not find union")

        assertEquals("type", definition.discriminator)

        assertEquals(
            setOf(
                "CustomDiscriminator",
                KotlinSerializationDiscriminatedUnion.SubClassWithDefaultDiscriminator::class.qualifiedName
            ),
            definition.members.map { it.discriminator }.toSet()
        )
    }

    @Test
    fun `discriminated unions with nesting`() {
        loader.loadClassesFromInheritanceTree<KotlinSerializationNestedDiscriminatedUnion>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationNestedDiscriminatedUnion.FirstLevelSealedClass>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationNestedDiscriminatedUnion.FirstLevelSealedClass.SecondLevelNestedClass>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationNestedDiscriminatedUnion.FirstLevelClassInheritingFromNested>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationNestedDiscriminatedUnion.FirstLevelNormalClass>()

        translator.translateType(
            JavaType.basic<KotlinSerializationNestedDiscriminatedUnion>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        val definition =
            api.discriminatedUnionDefinitions.find { it.type.name == KotlinSerializationNestedDiscriminatedUnion::class.simpleName }
                ?: fail("could not find union")

        assertEquals("type", definition.discriminator)

        assertEquals(
            setOf(
                KotlinSerializationNestedDiscriminatedUnion.FirstLevelNormalClass::class.qualifiedName,
                KotlinSerializationNestedDiscriminatedUnion.FirstLevelSealedClass.SecondLevelNestedClass::class.qualifiedName,
                KotlinSerializationNestedDiscriminatedUnion.FirstLevelClassInheritingFromNested::class.qualifiedName,
            ),
            definition.members.map { it.discriminator }.toSet()
        )
    }

    @Test
    fun `discriminated union with UNQUALIFIED naming mode`() {
        settings.nestedClassNameMode = UNQUALIFIED

        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithCustomDiscriminator>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithDefaultDiscriminator>()

        translator.translateType(
            JavaType.basic<KotlinSerializationDiscriminatedUnion>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        val definition = api.discriminatedUnionDefinitions.find { it.type.name == "KotlinSerializationDiscriminatedUnion" }
            ?: fail("could not find union")

        // With UNQUALIFIED mode, nested classes should use simple names
        val memberTypes = definition.members.map { it.classDefinition.type.name }.toSet()
        assertEquals(setOf("SubClassWithDefaultDiscriminator", "SubClassWithCustomDiscriminator"), memberTypes)
    }

    @Test
    fun `discriminated union with QUALIFIED_DISCRIMINATED_UNIONS naming mode`() {
        val qualifiedApi = ApiDefinition()
        val qualifiedSettings = TranslationSettings()
        qualifiedSettings.nestedClassNameMode = QUALIFIED_DISCRIMINATED_UNIONS
        val qualifiedTranslator = TypeTranslator(qualifiedSettings, model, qualifiedApi)

        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithCustomDiscriminator>()
        loader.loadClassesFromInheritanceTree<KotlinSerializationDiscriminatedUnion.SubClassWithDefaultDiscriminator>()

        qualifiedTranslator.translateType(
            JavaType.basic<KotlinSerializationDiscriminatedUnion>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        val definition = qualifiedApi.discriminatedUnionDefinitions.find { it.type.name == "KotlinSerializationDiscriminatedUnion" }
            ?: fail("could not find union")

        val memberTypes = definition.members.map { it.classDefinition.type.name }.toSet()
        assertEquals(setOf("KotlinSerializationDiscriminatedUnion_SubClassWithDefaultDiscriminator", "KotlinSerializationDiscriminatedUnion_SubClassWithCustomDiscriminator"), memberTypes)
    }

    // Note: QUALIFIED mode behaves the same as QUALIFIED_DISCRIMINATED_UNIONS for discriminated unions,
    // so no separate test needed. The difference only affects non-discriminated-union nested classes.

    @Test
    fun `discriminated union with top-level subclasses should not be qualified in QUALIFIED_DISCRIMINATED_UNIONS mode`() {
        val qualifiedApi = ApiDefinition()
        val qualifiedSettings = TranslationSettings()
        qualifiedSettings.nestedClassNameMode = QUALIFIED_DISCRIMINATED_UNIONS
        val qualifiedTranslator = TypeTranslator(qualifiedSettings, model, qualifiedApi)

        loader.loadClassesFromInheritanceTree<TopLevelSealedClass>()
        loader.loadClassesFromInheritanceTree<TopLevelSubclass1>()
        loader.loadClassesFromInheritanceTree<TopLevelSubclass2>()

        qualifiedTranslator.translateType(
            JavaType.basic<TopLevelSealedClass>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        val definition = qualifiedApi.discriminatedUnionDefinitions.find { it.type.name == "TopLevelSealedClass" }
            ?: fail("could not find union")

        // Top-level subclasses should NOT be qualified with the sealed class name
        val memberTypes = definition.members.map { it.classDefinition.type.name }.toSet()
        assertEquals(setOf("TopLevelSubclass1", "TopLevelSubclass2"), memberTypes)
    }

    @Test
    fun `nested class naming with QUALIFIED mode`() {
        val qualifiedApi = ApiDefinition()
        val qualifiedSettings = TranslationSettings()
        qualifiedSettings.nestedClassNameMode = QUALIFIED
        val qualifiedTranslator = TypeTranslator(qualifiedSettings, model, qualifiedApi)

        loader.loadClassesFromInheritanceTree<OuterClassForNamingTest.NestedRequest>()

        qualifiedTranslator.translateType(
            JavaType.basic<OuterClassForNamingTest.NestedRequest>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        // With QUALIFIED mode, regular nested classes should be qualified
        val classDefinition = qualifiedApi.classDefinitions.find { it.type.name.contains("NestedRequest") }
            ?: fail("could not find NestedRequest definition")

        // The class name should include both outer class names
        assertTrue(classDefinition.type.name.contains("OuterClassForNamingTest"), "Expected type name to contain 'OuterClassForNamingTest', but was: ${classDefinition.type.name}")
        assertTrue(classDefinition.type.name.contains("NestedRequest"), "Expected type name to contain 'NestedRequest', but was: ${classDefinition.type.name}")
    }

    @Test
    fun `nested class naming with UNQUALIFIED mode`() {
        loader.loadClassesFromInheritanceTree<OuterClassForNamingTest.NestedRequest>()

        translator.translateType(
            JavaType.basic<OuterClassForNamingTest.NestedRequest>(),
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        )

        // With UNQUALIFIED mode (default), regular nested classes should use simple names
        val classDefinition = api.classDefinitions.find { it.type.name == "NestedRequest" }
            ?: fail("could not find NestedRequest definition with simple name")

        assertEquals("NestedRequest", classDefinition.type.name)
    }

    @Serializable
    class OuterClassForNamingTest {
        @Serializable
        data class NestedRequest(val value: String)
    }

    @Suppress("unused")
    @Test
    fun `inherited fields`() {
        @Serializable
        open class ParentClass(
            val parentParameter: Int,
            @Required val requiredParentProperty: String = "string",
            val parentProperty: String = "string"
        ) {
            val propertyWithoutBackingField: String
                get() = "not included"
        }

        @Serializable
        class ChildClass(
            val ownParameter: Int,
            @Required val requiredOwnProperty: String = "string",
            val ownProperty: String = "string",
            @Transient val transientProperty: String = "42",
            @SerialName("renamedPropertyNewName") val renamedProperty: String = "42",
            private val privateProperty: String = "42",
            @Required private val requiredPrivateProperty: String = "42",
            @Required private val isProperty: Boolean = false
        ) : ParentClass(42, "string", "string")

        loader.loadClassesFromInheritanceTree<ParentClass>()
        loader.loadClassesFromInheritanceTree<ChildClass>()

        translator.translateType(JavaType.basic<ChildClass>(), MockAnnotatedElement(), TypeEnvironment.empty())

        val classDefinition = api.classDefinitions.find { it.type.name == ChildClass::class.simpleName }
            ?: fail("could not find class")

        assertHasProperties(
            classDefinition,
            "ownParameter" to ApiType.Primitive.INTEGER,
            "ownProperty" to ApiType.Primitive.STRING.nullable(),
            "requiredOwnProperty" to ApiType.Primitive.STRING,
            "privateProperty" to ApiType.Primitive.STRING.nullable(),
            "renamedPropertyNewName" to ApiType.Primitive.STRING.nullable(),
            "requiredPrivateProperty" to ApiType.Primitive.STRING,
            "isProperty" to ApiType.Primitive.BOOLEAN,
            "parentParameter" to ApiType.Primitive.INTEGER,
            "parentProperty" to ApiType.Primitive.STRING.nullable(),
            "requiredParentProperty" to ApiType.Primitive.STRING
        )
    }

    @Test
    fun `a property outside the primary constructor is never serialized, so it's excluded entirely`() {
        @Suppress("unused")
        @Serializable
        class Foo(val name: String) {
            var extra: String = "never serialized"
        }

        val classDefinition = translateClass<Foo>()

        assertHasProperties(classDefinition, "name" to ApiType.Primitive.STRING)
    }

    @Test
    fun `translate kotlin type types to Java types`() {

        @Serializable
        @Suppress("unused")
        class MyClass(
            val stringProperty: String,
            val booleanProperty: Boolean,
            val intProperty: Int,
            val shortProperty: Short,
            val longProperty: Long,
            val floatProperty: Float,
            val doubleProperty: Double,
        )

        val classDefinition = translateClass<MyClass>()
        assertHasProperties(
            classDefinition,
            "stringProperty" to ApiType.Primitive.STRING,
            "booleanProperty" to ApiType.Primitive.BOOLEAN,
            "intProperty" to ApiType.Primitive.INTEGER,
            "shortProperty" to ApiType.Primitive.INTEGER,
            "longProperty" to ApiType.Primitive.INTEGER,
            "floatProperty" to ApiType.Primitive.FLOAT,
            "doubleProperty" to ApiType.Primitive.FLOAT,
        )
    }

    @Test
    fun `check that inline classes are translated as type-aliases`() {
        @Serializable
        @Suppress("unused")
        class MyClass(
            val integerProperty: Int,
            val integerValueTypeProperty: ValueInteger
        )

        loader.loadClassesFromInheritanceTree<ValueInteger>()

        val classDefinition = translateClass<MyClass>()
        assertHasProperties(
            classDefinition,
            "integerProperty" to ApiType.Primitive.INTEGER,
            "integerValueTypeProperty" to ApiType.BlackBox(ApiTypeName("ValueInteger"))
        )

        assertHasTypeAlias(api, "ValueInteger", ApiType.Primitive.INTEGER)
    }

    @Serializable
    sealed class KotlinSerializationDiscriminatedUnion {

        @Serializable
        class SubClassWithDefaultDiscriminator(val x: Int) : KotlinSerializationDiscriminatedUnion()

        @Serializable
        @SerialName("CustomDiscriminator")
        class SubClassWithCustomDiscriminator(val y: Int) : KotlinSerializationDiscriminatedUnion()
    }

    @Serializable
    sealed class KotlinSerializationNestedDiscriminatedUnion {

        @Serializable
        sealed class FirstLevelSealedClass : KotlinSerializationNestedDiscriminatedUnion() {
            @Serializable
            class SecondLevelNestedClass : FirstLevelSealedClass()
        }

        @Serializable
        class FirstLevelClassInheritingFromNested : FirstLevelSealedClass()

        @Serializable
        class FirstLevelNormalClass : KotlinSerializationNestedDiscriminatedUnion()
    }

    @Test
    fun `translating nullable types`() {
        @Serializable
        @Suppress("unused")
        class MyClass(
            val nullableIntegerProperty: Int?,
        )

        val classDefinition = translateClass<MyClass>()

        assertHasProperties(
            classDefinition,
            "nullableIntegerProperty" to ApiType.Nullable(ApiType.Primitive.INTEGER),
        )
    }

    @Test
    fun `translating kotlin collection types`() {

        @Serializable
        @Suppress("unused")
        class MyClass(
            val stringList: List<String>,
            val intCollection: List<Int>,
            val doubleSet: Set<Double>,
            val stringIntMap: Map<String, Int>,
            val mutableSet: MutableSet<Int>,
            val mutableList: MutableList<Int>,
            val mutableCollection: MutableList<Int>,
            val mutableMap: MutableMap<String, Int>,
            val nullableStringList: List<String?>,
        )

        val classDefinition = translateClass<MyClass>()

        assertHasProperties(
            classDefinition,
            "stringList" to ApiType.Array(ApiType.Primitive.STRING),
            "nullableStringList" to ApiType.Array(ApiType.Primitive.STRING.nullable()),
            "intCollection" to ApiType.Array(ApiType.Primitive.INTEGER),
            "doubleSet" to ApiType.Array(ApiType.Primitive.FLOAT),
            "stringIntMap" to ApiType.Dictionary(ApiType.Primitive.INTEGER),
            "mutableSet" to ApiType.Array(ApiType.Primitive.INTEGER),
            "mutableList" to ApiType.Array(ApiType.Primitive.INTEGER),
            "mutableCollection" to ApiType.Array(ApiType.Primitive.INTEGER),
            "mutableMap" to ApiType.Dictionary(ApiType.Primitive.INTEGER),
        )
    }

    @Test
    fun `generic class keeps a single shared definition with its own type variable open`() {
        loader.loadClassesFromInheritanceTree<GenericsContainer>()
        loader.loadClassesFromInheritanceTree<ResultPage<*>>()
        loader.loadClassesFromInheritanceTree<Employee>()
        loader.loadClassesFromInheritanceTree<Department>()

        val containerDefinition = translateClass<GenericsContainer>()

        assertEquals(
            ApiType.Class(ApiTypeName("ResultPage"), listOf(ApiType.Class("Employee"))),
            containerDefinition.properties.single { it.name == "employees" }.type
        )
        assertEquals(
            ApiType.Class(ApiTypeName("ResultPage"), listOf(ApiType.Class("Department"))),
            containerDefinition.properties.single { it.name == "departments" }.type
        )

        // exactly one shared definition for ResultPage, not one per instantiation
        val resultPageDefinition = api.classDefinitions.single { it.type.name == "ResultPage" }
        assertEquals(listOf("T"), resultPageDefinition.typeVariables)
        assertHasProperties(
            resultPageDefinition,
            "rows" to ApiType.Array(ApiType.Variable("T")),
            "pageNumber" to ApiType.Primitive.INTEGER,
            "totalPages" to ApiType.Primitive.INTEGER
        )
    }

    @Test
    fun `generic discriminated union with members that fix some of the union's own type variables`() {
        loader.loadClassesFromInheritanceTree<Either<*, *>>()
        loader.loadClassesFromInheritanceTree<Either.Left<*>>()
        loader.loadClassesFromInheritanceTree<Either.Right<*>>()

        translator.translateType(JavaType.basic<Either<*, *>>(), MockAnnotatedElement(), TypeEnvironment.empty())

        val union = api.discriminatedUnionDefinitions.find { it.type.name == "Either" } ?: fail("could not find union")
        assertEquals(setOf(Either.Left::class.qualifiedName, Either.Right::class.qualifiedName), union.members.map { it.discriminator }.toSet())

        val left = assertNotNull(union.members.find { it.discriminator == Either.Left::class.qualifiedName}).classDefinition
        assertEquals(listOf("L"), left.typeVariables)
        assertHasProperties(left, "value" to ApiType.Variable("L"))

        val right = assertNotNull(union.members.find { it.discriminator == Either.Right::class.qualifiedName }).classDefinition
        assertEquals(listOf("R"), right.typeVariables)
        assertHasProperties(right, "value" to ApiType.Variable("R"))
    }

    @Test
    fun `nullability of a type argument is preserved through a generic class`() {
        loader.loadClassesFromInheritanceTree<NullableBoxContainer>()
        loader.loadClassesFromInheritanceTree<Box<*>>()

        val containerDefinition = translateClass<NullableBoxContainer>()

        assertEquals(
            ApiType.Class(ApiTypeName("Box"), listOf(ApiType.Nullable(ApiType.Primitive.STRING))),
            containerDefinition.properties.single { it.name == "box" }.type
        )
    }

    private fun translateType(type: JavaType): ApiType =
        translator.translateType(
            type,
            MockAnnotatedElement(),
            TypeEnvironment.empty()
        ) // TODO: create environment from type

    private inline fun <reified T : Any> translateType(): ApiType =
        translateType(JavaType.basic<T>())

    private inline fun <reified T : Any> translateClass(): ClassDefinition {
        loader.loadClassesFromInheritanceTree<T>()
        val apiType = translateType<T>() as ApiType.Class

        return api.classDefinitions.find { d -> apiType.name.name.startsWith(d.type.name) }
            ?: fail("could not find definition for $apiType")
    }
}

// Test classes for top-level sealed class scenario
@Serializable
sealed class TopLevelSealedClass

@Serializable
class TopLevelSubclass1(val value1: String) : TopLevelSealedClass()

@Serializable
class TopLevelSubclass2(val value2: Int) : TopLevelSealedClass()

@Serializable
class ResultPage<T>(val rows: List<T>, val pageNumber: Int, val totalPages: Int)

@Serializable
class Employee(val name: String)

@Serializable
class Department(val name: String)

@Serializable
class GenericsContainer(val employees: ResultPage<Employee>, val departments: ResultPage<Department>)

@Serializable
class Box<T>(val value: T)

@Serializable
class NullableBoxContainer(val box: Box<String?>)

@Serializable
sealed class Either<out L, out R> {

    @Serializable
    data class Left<out L>(val value: L) : Either<L, Nothing>()

    @Serializable
    data class Right<out R>(val value: R) : Either<Nothing, R>()
}

enum class UnannotatedEnum { A, B }

@Serializable
enum class AnnotatedEnum { A, B }
