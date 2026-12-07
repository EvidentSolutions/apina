package fi.evident.apina.output.ts

import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.model.type.JavaType
import fi.evident.apina.java.model.type.TypeEnvironment
import fi.evident.apina.java.reader.TestClassMetadataLoader
import fi.evident.apina.model.ApiDefinition
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.spring.MockAnnotatedElement
import fi.evident.apina.spring.TypeTranslator
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

/**
 * A sealed class whose members are themselves generic, fixing some of the sealed
 * class's own type parameters (e.g. `Left<L> : Either<L, Nothing>`).
 *
 * Each member keeps its own type variables and gets a correct, independent
 * ClassDefinition/interface/serializer (see [fi.evident.apina.spring.KotlinSerializationTypeTranslatorTest]
 * for the model-level coverage of that). The union itself is generic too: its own
 * type variables are tracked on [fi.evident.apina.model.DiscriminatedUnionDefinition],
 * so a use-site of `Either<Employee, String>` can pass its own argument serializers
 * down to whichever member turns out to be active at runtime.
 */
class GenericDiscriminatedUnionTest {

    @Serializable
    sealed class Either<out L, out R> {
        @Serializable
        data class Left<out L>(val value: L) : Either<L, Nothing>()

        @Serializable
        data class Right<out R>(val value: R) : Either<Nothing, R>()
    }

    private val output = generate()

    @Test
    fun `each member keeps its own type parameter and is independently valid TypeScript`() {
        assertContains(output, "export interface Left<L> {")
        assertContains(output, "value: L;")
        assertContains(output, "export interface Right<R> {")
        assertContains(output, "value: R;")

        // the synthesized "_Tagged" member interfaces keep the member's own type parameter...
        assertContains(output, "export interface Either_Left<L> extends Left<L> {")
        assertContains(output, "export interface Either_Right<R> extends Right<R> {")
    }

    @Test
    fun `the union itself is generic and passes its own type variables down to each member`() {
        assertContains(output, "export type Either<L, R> = Either_Left<L> | Either_Right<R>;")
    }

    @Test
    fun `the generated serializer threads the union's own argument serializers to the active member`() {
        // Left and Right each get their own generic serializer, as any other generic class would...
        assertContains(output, "registerGenericClassSerializer<Left<any>>('Left', (arg0: Serializer) => ({")
        assertContains(output, "registerGenericClassSerializer<Right<any>>('Right', (arg0: Serializer) => ({")

        // ...and the union's own generic serializer forwards its own arg0 (for L) and arg1
        // (for R) straight through to whichever member ends up handling them.
        assertContains(output, "registerGenericDiscriminatedUnionSerializer<Either<any, any>>('Either', 'type', (arg0: Serializer, arg1: Serializer) => ({")
        assertContains(output, "'fi.evident.apina.output.ts.GenericDiscriminatedUnionTest.Either.Left': ['Left', arg0]")
        assertContains(output, "'fi.evident.apina.output.ts.GenericDiscriminatedUnionTest.Either.Right': ['Right', arg1]")
    }

    private fun generate(): String {
        val api = ApiDefinition()
        val settings = TranslationSettings()
        val loader = TestClassMetadataLoader()
        val model = JavaModel(loader)
        val translator = TypeTranslator(settings, model, api)

        loader.loadClassesFromInheritanceTree<Either<*, *>>()
        loader.loadClassesFromInheritanceTree<Either.Left<*>>()
        loader.loadClassesFromInheritanceTree<Either.Right<*>>()
        translator.translateType(JavaType.basic<Either<*, *>>(), MockAnnotatedElement(), TypeEnvironment.empty())

        val generator = TypeScriptES6Generator(api, settings)
        generator.writeApi()
        return generator.output
    }
}
