@file:Suppress("PLUGIN_IS_NOT_ENABLED")

package fi.evident.apina.spring

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.annotation.JsonTypeName
import com.fasterxml.jackson.annotation.JsonUnwrapped
import fi.evident.apina.annotation.ApinaBlackBox
import fi.evident.apina.annotation.ApinaBrandedPrimitive
import fi.evident.apina.annotation.ApinaImportFrom
import fi.evident.apina.annotation.ApinaName
import fi.evident.apina.annotation.ApinaPrimitiveType
import fi.evident.apina.java.model.JavaClass
import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.model.type.JavaType
import fi.evident.apina.java.model.type.TypeEnvironment
import fi.evident.apina.java.model.type.TypeSchema
import fi.evident.apina.java.reader.TestClassMetadataLoader
import fi.evident.apina.model.ApiDefinition
import fi.evident.apina.model.ClassDefinition
import fi.evident.apina.model.EnumDefinition
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import fi.evident.apina.spring.testclasses.*
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.Collections.emptyList
import java.util.Collections.singletonMap
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

class TypeTranslatorTest {

    private val api = ApiDefinition()
    private val settings = TranslationSettings()
    private val loader = TestClassMetadataLoader()
    private val model = JavaModel(loader)
    private val translator = TypeTranslator(settings, model, api)

    @Test
    fun `translating class with value and inline classes`() {
        val classDefinition = translateClass<ClassWithValueClasses>()

        assertEquals(ApiTypeName(ClassWithValueClasses::class.java.simpleName), classDefinition.type)
        assertHasProperties(
            classDefinition,
            // These are body-declared `var`s with a real initializer and no backing
            // constructor parameter: Jackson leaves them at that initial value when
            // the JSON omits them, so they're optional on input, same as a defaultable
            // constructor parameter.
            "valueString" to ApiType.OptionalOnInput(ApiType.Primitive.STRING),
            "valueInteger" to ApiType.OptionalOnInput(ApiType.Primitive.INTEGER),
            "nestedValueInteger" to ApiType.OptionalOnInput(ApiType.Primitive.INTEGER),
            // Declared as a function (`fun getGetterValue()`), not a Kotlin property:
            // there's no metadata tying it to any initializer, so it's left untouched.
            "getterValue" to ApiType.Primitive.STRING
        )
    }

    @Test
    fun `translating class with field properties`() {
        val classDefinition = translateClass<ClassWithFieldProperties>()

        assertEquals(ApiTypeName(ClassWithFieldProperties::class.java.simpleName), classDefinition.type)
        assertHasProperties(
            classDefinition,
            "intField" to ApiType.Primitive.INTEGER,
            "floatField" to ApiType.Primitive.FLOAT,
            "doubleField" to ApiType.Primitive.FLOAT,
            "integerField" to ApiType.Primitive.INTEGER,
            "stringField" to ApiType.Primitive.STRING,
            "booleanField" to ApiType.Primitive.BOOLEAN,
            "booleanNonPrimitiveField" to ApiType.Primitive.BOOLEAN,
            "intArrayField" to ApiType.Array(ApiType.Primitive.INTEGER),
            "rawCollectionField" to ApiType.Array(ApiType.Primitive.ANY),
            "wildcardMapField" to ApiType.Dictionary(ApiType.Primitive.ANY),
            "rawMapField" to ApiType.Dictionary(ApiType.Primitive.ANY),
            "stringIntegerMapField" to ApiType.Dictionary(ApiType.Primitive.INTEGER),
            "objectField" to ApiType.Primitive.ANY,
            "stringCollectionField" to ApiType.Array(ApiType.Primitive.STRING)
        )
    }

    @Test
    fun `translating class with getter properties`() {
        val classDefinition = translateClass<ClassWithGetters>()

        assertEquals(ApiTypeName(ClassWithGetters::class.java.simpleName), classDefinition.type)
        assertHasProperties(
            classDefinition,
            "int" to ApiType.Primitive.INTEGER,
            "integer" to ApiType.Primitive.INTEGER,
            "string" to ApiType.Primitive.STRING,
            "boolean" to ApiType.Primitive.BOOLEAN,
            "booleanNonPrimitive" to ApiType.Primitive.BOOLEAN
        )
    }

    @Test
    fun `translating class with overlapping field and getter`() {
        val classDefinition = translateClass<TypeWithOverlappingFieldAndGetter>()

        assertHasProperties(classDefinition, "foo" to ApiType.Primitive.STRING)
    }

    @Test
    fun `translate void type`() {
        assertEquals(ApiType.Primitive.VOID, translateType(JavaType.Basic.VOID))
    }

    @Test
    fun `translate black-box type`() {
        settings.blackBoxClasses.addPattern("foo\\..+")

        assertEquals(
            ApiType.BlackBox(ApiTypeName("Baz")),
            translateType(JavaType.Basic("foo.bar.Baz"))
        )
    }

    @Test
    fun `translate black-box type annotated with @ApinaBlackBox`() {
        @ApinaBlackBox
        @Suppress("unused")
        class Foo

        loader.loadClassesFromInheritanceTree<Foo>()

        assertEquals(ApiType.BlackBox(ApiTypeName("Foo")), translateType<Foo>())
    }

    @Test
    fun `override translated class name with @ApinaName`() {
        @ApinaName("MyOverriddenFoo")
        @Suppress("unused")
        class Foo(val foo: String)

        assertEquals("MyOverriddenFoo", translateClass<Foo>().type.name)
    }

    @Test
    fun `@ApinaImportFrom marks a type as imported instead of generating it`() {
        @ApinaImportFrom("my-module")
        @Suppress("unused")
        class Foo

        loader.loadClassesFromInheritanceTree<Foo>()

        assertEquals(ApiType.BlackBox(ApiTypeName("Foo")), translateType<Foo>())
        assertEquals(
            setOf(ApiTypeName("Foo")),
            settings.imports.single { it.moduleName == "my-module" }.types
        )
    }

    @Test
    fun `@ApinaBrandedPrimitive registers a branded type with an explicit implementation type`() {
        @ApinaBrandedPrimitive(ApinaPrimitiveType.STRING)
        @Suppress("unused")
        class UserId(val value: String)

        loader.loadClassesFromInheritanceTree<UserId>()

        assertEquals(ApiType.BlackBox(ApiTypeName("UserId")), translateType<UserId>())

        val branded = settings.brandedPrimitiveTypes.single { it.brandedType == ApiTypeName("UserId") }
        assertEquals(ApiType.Primitive.STRING, branded.implementationType)
    }

    @Test
    fun `translating optional types`() {
        val classDefinition = translateClass<ClassWithOptionalTypes>()

        assertEquals(ApiTypeName(ClassWithOptionalTypes::class.java.simpleName), classDefinition.type)
        assertHasProperties(
            classDefinition,
            "optionalString" to ApiType.Nullable(ApiType.Primitive.STRING),
            "optionalInt" to ApiType.Nullable(ApiType.Primitive.INTEGER),
            "optionalLong" to ApiType.Nullable(ApiType.Primitive.INTEGER),
            "optionalDouble" to ApiType.Nullable(ApiType.Primitive.FLOAT)
        )
    }

    @Test
    fun `types with @JsonValue should be translated as aliased types`() {
        loader.loadClassesFromInheritanceTree<ClassWithJsonValue>()
        val apiType = translateType<ClassWithJsonValue>()

        assertEquals(ApiType.BlackBox(ApiTypeName("ClassWithJsonValue")), apiType)
        assertEquals(singletonMap(ApiTypeName("ClassWithJsonValue"), ApiType.Primitive.STRING), api.typeAliases)
    }

    @Test
    fun `duplicate class names`() {
        val class1 =
            JavaClass(JavaType.Basic("foo.MyClass"), JavaType.Basic("java.lang.Object"), emptyList(), 0, TypeSchema())
        val class2 =
            JavaClass(JavaType.Basic("bar.MyClass"), JavaType.Basic("java.lang.Object"), emptyList(), 0, TypeSchema())

        loader.addClass(class1)
        loader.addClass(class2)
        val env = TypeEnvironment.empty()

        translator.translateType(class1.type, class1, env)

        assertFailsWith<DuplicateClassNameException> {
            translator.translateType(class2.type, class2, env)
        }
    }

    @Nested
    inner class `handling @JsonIgnore` {

        @Test
        fun `class hierarchy with ignores`() {
            val classDefinition = translateClass<TypeWithIgnoresAndSuperClass>()

            assertHasProperties(classDefinition, "bar", "baz")
        }

        @Test
        fun `ignores can be overridden in sub classes`() {
            val classDefinition = translateClass<TypeWithOverridingIgnore>()

            assertHasProperties(classDefinition, "foo")
        }
    }

    @Nested
    inner class `translating records` {
        @Test
        fun `simple records`() {
            val classDefinition = translateClass<SimpleRecord>()

            assertHasProperties(classDefinition, "foo", "bar")
        }
    }

    @Test
    fun `ignore properties annotated with java beans Transient`() {
        val classDefinition = translateClass<ClassWithTransientIgnore>()

        assertHasProperties(classDefinition, "bar")
    }

    @Test
    fun `ignore properties annotated with Spring Data Transient`() {
        val classDefinition = translateClass<ClassWithSpringDataTransient>()

        assertHasProperties(classDefinition, "foo")
    }

    @Test
    fun `ignore transient fields`() {
        val classDefinition = translateClass<ClassWithTransientFields>()

        assertHasProperties(classDefinition, "foo", "baz")
    }

    @Test
    fun `interface with properties`() {
        val classDefinition = translateClass<TypeWithPropertiesFromInterface>()

        assertHasProperties(
            classDefinition,
            "foo" to ApiType.Primitive.STRING,
            "bar" to ApiType.Primitive.STRING
        )
    }

    @Test
    fun `enum translation`() {
        val enumDefinition = translateEnum<TestEnum>()

        assertEquals(listOf("FOO", "BAR", "BAZ"), enumDefinition.constants)
    }

    @Test
    fun `generic type without known parameters`() {
        // A raw/wildcard use-site doesn't give us any information about its type
        // arguments, but the class's own canonical shape is unaffected: it's built
        // once, independently of the use-site, with its own type variable left open.
        val classDefinition = translateClass<GenericType<*>>()

        assertEquals(listOf("T"), classDefinition.typeVariables)
        assertHasProperties(classDefinition, "genericField" to ApiType.Variable("T"))
    }

    @Test
    fun `generic type use site carries type arguments`() {
        class Container {
            @Suppress("unused")
            lateinit var page: GenericType<String>
        }

        loader.loadClassesFromInheritanceTree<Container>()
        loader.loadClassesFromInheritanceTree<GenericType<*>>()

        val containerDefinition = translateClass<Container>()
        val pageType = containerDefinition.properties.single { it.name == "page" }.type

        assertEquals(ApiType.Class(ApiTypeName("GenericType"), listOf(ApiType.Primitive.STRING)), pageType)

        val genericTypeDefinition = api.classDefinitions.single { it.type.name == "GenericType" }
        assertEquals(listOf("T"), genericTypeDefinition.typeVariables)
        assertHasProperties(genericTypeDefinition, "genericField" to ApiType.Variable("T"))
    }

    @Test
    fun `two instantiations of the same generic type in the same model don't clobber each other`() {
        class Foo
        class Bar

        class Container {
            @Suppress("unused")
            lateinit var foo: GenericType<Foo>

            @Suppress("unused")
            lateinit var bar: GenericType<Bar>
        }

        loader.loadClassesFromInheritanceTree<Container>()
        loader.loadClassesFromInheritanceTree<GenericType<*>>()
        loader.loadClassesFromInheritanceTree<Foo>()
        loader.loadClassesFromInheritanceTree<Bar>()

        val containerDefinition = translateClass<Container>()

        assertEquals(
            ApiType.Class(ApiTypeName("GenericType"), listOf(ApiType.Class("Foo"))),
            containerDefinition.properties.single { it.name == "foo" }.type
        )
        assertEquals(
            ApiType.Class(ApiTypeName("GenericType"), listOf(ApiType.Class("Bar"))),
            containerDefinition.properties.single { it.name == "bar" }.type
        )

        // only one shared ClassDefinition for GenericType, not one per instantiation
        assertEquals(1, api.classDefinitions.count { it.type.name == "GenericType" })
    }

    @Test
    fun `generic type with two type parameters`() {
        class Pair2<A, B>(@Suppress("unused") val first: A, @Suppress("unused") val second: B)

        class Container {
            @Suppress("unused")
            lateinit var pair: Pair2<String, Int>
        }

        loader.loadClassesFromInheritanceTree<Container>()
        loader.loadClassesFromInheritanceTree<Pair2<*, *>>()

        translateClass<Container>()

        val pairDefinition = api.classDefinitions.single { it.type.name == "Pair2" }
        assertEquals(listOf("A", "B"), pairDefinition.typeVariables)
        assertHasProperties(
            pairDefinition,
            "first" to ApiType.Variable("A"),
            "second" to ApiType.Variable("B")
        )
    }

    @Test
    fun `nested generics`() {
        class Box<T>(@Suppress("unused") val value: T)

        class Container {
            @Suppress("unused")
            lateinit var boxOfBoxes: Box<Box<String>>
        }

        loader.loadClassesFromInheritanceTree<Container>()
        loader.loadClassesFromInheritanceTree<Box<*>>()

        val containerDefinition = translateClass<Container>()

        assertEquals(
            ApiType.Class(
                ApiTypeName("Box"),
                listOf(ApiType.Class(ApiTypeName("Box"), listOf(ApiType.Primitive.STRING)))
            ),
            containerDefinition.properties.single { it.name == "boxOfBoxes" }.type
        )
    }

    @Test
    fun `generic type used recursively doesn't infinitely loop`() {
        class TreeNode<T>(@Suppress("unused") val value: T, @Suppress("unused") val children: List<TreeNode<T>>)

        class Container {
            @Suppress("unused")
            lateinit var tree: TreeNode<String>
        }

        loader.loadClassesFromInheritanceTree<Container>()
        loader.loadClassesFromInheritanceTree<TreeNode<*>>()

        translateClass<Container>()

        val treeDefinition = api.classDefinitions.single { it.type.name == "TreeNode" }
        assertEquals(listOf("T"), treeDefinition.typeVariables)
        assertHasProperties(
            treeDefinition,
            "value" to ApiType.Variable("T"),
            "children" to ApiType.Array(ApiType.Class(ApiTypeName("TreeNode"), listOf(ApiType.Variable("T"))))
        )
    }

    @Test
    fun `generic type inherited by fixing parameters`() {
        val classDefinition = translateClass<SubTypeOfGenericType>()

        assertHasProperties(classDefinition, "genericField" to ApiType.Primitive.STRING)
    }

    @Test
    fun `generic type inherited through middle type`() {
        val classDefinition = translateClass<SecondOrderSubTypeOfGenericType>()

        assertHasProperties(classDefinition, "genericField" to ApiType.Primitive.STRING)
    }

    @Test
    fun `generic type inherited through middle type that parameterizes with variable`() {
        val classDefinition = translateClass<SubTypeOfGenericTypeParameterizedWithVariable>()

        assertHasProperties(classDefinition, "genericField" to ApiType.Array(ApiType.Primitive.STRING))
    }

    @Test
    fun `generic type parameters are translated for unknown generic types`() {
        class Foo
        class Bar

        @Suppress("unused")
        class GenericType<T, S>

        class Root {
            @Suppress("unused")
            lateinit var foo: GenericType<Foo, Bar>
        }

        loader.loadClassesFromInheritanceTree<Root>()
        loader.loadClassesFromInheritanceTree<GenericType<*, *>>()
        loader.loadClassesFromInheritanceTree<Foo>()
        loader.loadClassesFromInheritanceTree<Bar>()
        translator.translateType(JavaType.basic<Root>(), MockAnnotatedElement(), TypeEnvironment.empty())

        assertTrue(api.classDefinitions.any { it.type.name == "Foo" }, "Class definition for Foo is created")
        assertTrue(api.classDefinitions.any { it.type.name == "Bar" }, "Class definition for Bar is created")
    }

    @Test
    fun `unbound type variable`() {
        @Suppress("unused")
        abstract class Bar<A>
        class Foo<B> : Bar<B>()

        assertEquals("Foo", translateClass<Foo<*>>().type.name)
    }

    interface GenericSuperType<out T> {
        @Suppress("unused")
        fun get(): T
    }

    interface GenericSubType<out T> : GenericSuperType<T>

    @Test
    fun `shadowed types should not prevent translation`() {
        translateClass<GenericSubType<String>>()
    }

    @Nested
    inner class `discriminated unions` {

        @Test
        fun `translating discriminated unions`() {
            loader.loadClassesFromInheritanceTree<Vehicle>()
            loader.loadClassesFromInheritanceTree<Vehicle.Car>()
            loader.loadClassesFromInheritanceTree<Vehicle.Truck>()

            translator.translateType(JavaType.basic<Vehicle>(), MockAnnotatedElement(), TypeEnvironment.empty())

            assertEquals(1, api.discriminatedUnionDefinitions.size)
            val definition = api.discriminatedUnionDefinitions.first()
            assertEquals("Vehicle", definition.type.name)
            assertEquals("type", definition.discriminator)

            val members = definition.members
            assertEquals(2, members.size)
            assertEquals(setOf("car", "truck"), members.map { it.discriminator }.toSet())
            assertEquals("Car", members.find { it.discriminator == "car" }?.classDefinition?.type?.name)
            assertEquals("Truck", members.find { it.discriminator == "truck" }?.classDefinition?.type?.name)

            // ensure that subclasses themselves are not translated
            assertEquals(0, api.classDefinitions.size)
        }

        @Test
        fun `members that fix some of the union's own type variables`() {
            loader.loadClassesFromInheritanceTree<GenericEither<*, *>>()
            loader.loadClassesFromInheritanceTree<GenericEither.Left<*>>()
            loader.loadClassesFromInheritanceTree<GenericEither.Right<*>>()

            translator.translateType(
                JavaType.basic<GenericEither<*, *>>(),
                MockAnnotatedElement(),
                TypeEnvironment.empty()
            )

            val definition = api.discriminatedUnionDefinitions.single()
            assertEquals(listOf("L", "R"), definition.typeVariables)

            val left = requireNotNull(definition.members.find { it.discriminator == "left" })
            assertEquals(listOf("L"), left.classDefinition.typeVariables)
            assertEquals(listOf(ApiType.Variable("L"), ApiType.Primitive.ANY), left.typeArguments)

            val right = requireNotNull(definition.members.find { it.discriminator == "right" })
            assertEquals(listOf("R"), right.classDefinition.typeVariables)
            assertEquals(listOf(ApiType.Primitive.ANY, ApiType.Variable("R")), right.typeArguments)
        }

        @Test
        fun `without @JsonSubtypes`() {
            loader.loadClassesFromInheritanceTree<Vehicle2>()
            loader.loadClassesFromInheritanceTree<Vehicle2.Car>()
            loader.loadClassesFromInheritanceTree<Vehicle2.Truck>()

            val translator = TypeTranslator(settings, model, api)
            translator.translateType(JavaType.basic<Vehicle2>(), MockAnnotatedElement(), TypeEnvironment.empty())

            assertEquals(1, api.discriminatedUnionDefinitions.size)
            val definition = api.discriminatedUnionDefinitions.first()
            assertEquals("Vehicle2", definition.type.name)
            assertEquals("type", definition.discriminator)

            val members = definition.members
            assertEquals(2, members.size)
            assertEquals(setOf("car", "truck"), members.map { it.discriminator }.toSet())
            assertEquals("Car", members.find { it.discriminator == "car" }?.classDefinition?.type?.name)
            assertEquals("Truck", members.find { it.discriminator == "truck" }?.classDefinition?.type?.name)

            // ensure that subclasses themselves are not translated
            assertEquals(0, api.classDefinitions.size)
        }

        @Test
        fun `top-level subclasses should not be qualified in QUALIFIED_DISCRIMINATED_UNIONS mode`() {
            val qualifiedApi = ApiDefinition()
            val qualifiedSettings = TranslationSettings()
            qualifiedSettings.nestedClassNameMode =
                fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED_DISCRIMINATED_UNIONS
            val qualifiedTranslator = TypeTranslator(qualifiedSettings, model, qualifiedApi)

            loader.loadClassesFromInheritanceTree<TopLevelVehicle>()
            loader.loadClassesFromInheritanceTree<TopLevelCar>()
            loader.loadClassesFromInheritanceTree<TopLevelBike>()

            qualifiedTranslator.translateType(
                JavaType.basic<TopLevelVehicle>(),
                MockAnnotatedElement(),
                TypeEnvironment.empty()
            )

            assertEquals(1, qualifiedApi.discriminatedUnionDefinitions.size)
            val definition = qualifiedApi.discriminatedUnionDefinitions.first()
            assertEquals("TopLevelVehicle", definition.type.name)

            // Top-level subclasses should NOT be qualified with the sealed class name
            val memberTypes = definition.members.map { it.classDefinition.type.name }.toSet()
            assertEquals(setOf("TopLevelCar", "TopLevelBike"), memberTypes)
        }

        @Test
        fun `nested subclasses should be qualified in QUALIFIED_DISCRIMINATED_UNIONS mode`() {
            val qualifiedApi = ApiDefinition()
            val qualifiedSettings = TranslationSettings()
            qualifiedSettings.nestedClassNameMode =
                fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED_DISCRIMINATED_UNIONS
            val qualifiedTranslator = TypeTranslator(qualifiedSettings, model, qualifiedApi)

            loader.loadClassesFromInheritanceTree<Vehicle>()
            loader.loadClassesFromInheritanceTree<Vehicle.Car>()
            loader.loadClassesFromInheritanceTree<Vehicle.Truck>()

            qualifiedTranslator.translateType(
                JavaType.basic<Vehicle>(),
                MockAnnotatedElement(),
                TypeEnvironment.empty()
            )

            assertEquals(1, qualifiedApi.discriminatedUnionDefinitions.size)
            val definition = qualifiedApi.discriminatedUnionDefinitions.first()
            assertEquals("Vehicle", definition.type.name)

            // Nested subclasses SHOULD be qualified with the parent class name
            val memberTypes = definition.members.map { it.classDefinition.type.name }.toSet()
            assertEquals(setOf("Vehicle_Car", "Vehicle_Truck"), memberTypes)
        }
    }

    @Test
    fun `translating unwrapped properties`() {

        @Suppress("unused")
        class Name(val first: String, val last: String)

        @Suppress("unused")
        class Person(@get:JsonUnwrapped val name: Name, val age: Int)

        loader.loadClassesFromInheritanceTree<Name>()
        loader.loadClassesFromInheritanceTree<Person>()

        translator.translateType(JavaType.basic<Person>(), MockAnnotatedElement(), TypeEnvironment.empty())

        assertEquals(1, api.classDefinitionCount)
        val person = api.classDefinitions.find { it.type.name == "Person" } ?: error("no Person found")
        assertEquals(setOf("age", "first", "last"), person.properties.map { it.name }.toSet())
    }

    @Test
    fun `translating unwrapped with prefixes and suffixes`() {

        @Suppress("unused")
        class Name(val first: String, val last: String)

        @Suppress("unused")
        class Person(
            @get:JsonUnwrapped(suffix = "Name") val name: Name,
            @get:JsonUnwrapped(prefix = "foo", suffix = "bar") val name2: Name,
            val age: Int
        )

        loader.loadClassesFromInheritanceTree<Name>()
        loader.loadClassesFromInheritanceTree<Person>()

        translator.translateType(JavaType.basic<Person>(), MockAnnotatedElement(), TypeEnvironment.empty())

        assertEquals(1, api.classDefinitionCount)
        val person = api.classDefinitions.find { it.type.name == "Person" } ?: error("no Person found")
        assertEquals(
            setOf("age", "firstName", "lastName", "foofirstbar", "foolastbar"),
            person.properties.map { it.name }.toSet()
        )
    }

    @Test
    fun `override translated class name`() {

        @Suppress("unused")
        class Foo(val foo: String)

        settings.nameTranslator.registerClassName(Foo::class.java.name, "MyOverriddenFoo")

        assertEquals("MyOverriddenFoo", translateClass<Foo>().type.name)
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes(
        JsonSubTypes.Type(value = Vehicle.Car::class, name = "car"),
        JsonSubTypes.Type(value = Vehicle.Truck::class, name = "truck")
    )
    abstract class Vehicle {
        class Car : Vehicle()
        class Truck : Vehicle()
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes(
        JsonSubTypes.Type(value = GenericEither.Left::class, name = "left"),
        JsonSubTypes.Type(value = GenericEither.Right::class, name = "right")
    )
    abstract class GenericEither<L, R> {
        class Left<L>(val value: L) : GenericEither<L, Nothing>()
        class Right<R>(val value: R) : GenericEither<Nothing, R>()
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    abstract class Vehicle2 {
        @JsonTypeName("car")
        class Car : Vehicle2()

        @JsonTypeName("truck")
        class Truck : Vehicle2()
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes(
        JsonSubTypes.Type(value = TopLevelCar::class, name = "car"),
        JsonSubTypes.Type(value = TopLevelBike::class, name = "bike")
    )
    abstract class TopLevelVehicle

    @Test
    fun `Jackson treats a defaultable constructor parameter as optional on input`() {
        @Suppress("unused")
        class Employee(val name: String, val title: String = "Engineer")

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(
            classDefinition,
            "name" to ApiType.Primitive.STRING,
            "title" to ApiType.OptionalOnInput(ApiType.Primitive.STRING)
        )
    }

    @Test
    fun `JsonProperty(required = true) does not stop Jackson from treating a default as optional on input`() {
        // Verified against actual jackson-databind/jackson-module-kotlin behavior: a
        // Kotlin default on a constructor parameter always wins over `required = true`
        // when the JSON key is absent, so this annotation can't be used to turn the
        // property back into a required one.
        @Suppress("unused")
        class Employee(val name: String, @get:JsonProperty(required = true) val title: String = "Engineer")

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(
            classDefinition,
            "name" to ApiType.Primitive.STRING,
            "title" to ApiType.OptionalOnInput(ApiType.Primitive.STRING)
        )
    }

    @Test
    fun `class-level JsonInclude(NON_DEFAULT) makes a defaultable property optional on both sides instead`() {
        @Suppress("unused")
        @JsonInclude(JsonInclude.Include.NON_DEFAULT)
        class Employee(val name: String, val title: String = "Engineer")

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(
            classDefinition,
            "name" to ApiType.Primitive.STRING,
            "title" to ApiType.Primitive.STRING.nullable()
        )
    }

    @Test
    fun `a nullable defaultable property is folded to Nullable, not OptionalOnInput`() {
        @Suppress("unused")
        class Employee(val name: String, val title: String? = "Engineer")

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(
            classDefinition,
            "name" to ApiType.Primitive.STRING,
            "title" to ApiType.Primitive.STRING.nullable()
        )
    }

    @Test
    fun `a lateinit property with no constructor parameter is left untouched`() {
        @Suppress("unused")
        class Employee {
            lateinit var title: String
        }

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(classDefinition, "title" to ApiType.Primitive.STRING)
    }

    @Test
    fun `an immutable body-declared val with no setter is left untouched, not treated as optional`() {
        // Same "Jackson has no way to set this at all" situation as a getter-only
        // property: no constructor parameter and no setter, so it belongs with the
        // output-only properties being deferred, not with the defaultable ones.
        @Suppress("unused")
        class Employee(val name: String) {
            val title: String = "Engineer"
        }

        loader.loadClassesFromInheritanceTree<Employee>()
        val classDefinition = translateClass<Employee>()

        assertHasProperties(
            classDefinition,
            "name" to ApiType.Primitive.STRING,
            "title" to ApiType.Primitive.STRING
        )
    }

    @Test
    fun `Jackson doesn't detect any default for a plain Java class`() {
        val classDefinition = translateClass<ClassWithDefaultValueInJava>()

        assertHasProperties(classDefinition, "title" to ApiType.Primitive.STRING)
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

        return api.classDefinitions.find { it.type == apiType.name }
            ?: fail("could not find definition for $apiType")
    }

    private inline fun <reified T : Enum<T>> translateEnum(): EnumDefinition {
        loader.loadClassesFromInheritanceTree<T>()
        val apiType = translateType<T>() as ApiType.Class

        return api.enumDefinitions.find { it.type == apiType.name }
            ?: fail("could not find definition for $apiType")
    }
}

// Top-level subclasses for testing discriminated unions with non-nested subclasses
class TopLevelCar : TypeTranslatorTest.TopLevelVehicle()
class TopLevelBike : TypeTranslatorTest.TopLevelVehicle()
