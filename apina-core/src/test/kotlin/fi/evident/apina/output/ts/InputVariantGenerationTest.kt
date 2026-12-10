package fi.evident.apina.output.ts

import fi.evident.apina.model.ApiDefinition
import fi.evident.apina.model.ClassDefinition
import fi.evident.apina.model.DiscriminatedUnionDefinition
import fi.evident.apina.model.PropertyDefinition
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class InputVariantGenerationTest {

    @Test
    fun `a class with a foreign BlackBox field next to a defaultable field only splits the defaultable field`() {
        val api = ApiDefinition()
        api.addBlackBox(ApiTypeName("Instant"))

        val event = ClassDefinition(ApiTypeName("Event"))
        event.addProperty(PropertyDefinition("timestamp", ApiType.Class("Instant")))
        event.addProperty(PropertyDefinition("note", ApiType.OptionalOnInput(ApiType.Primitive.STRING)))
        api.addClassDefinition(event)

        val output = generate(api)

        // The BlackBox type itself is rendered as an empty opaque placeholder, never expanded.
        assertContains(output, "export type Instant = {};")

        assertContains(output, """
            export interface Event {
                note: string;
                timestamp: Instant;
            }
        """.trimIndent())

        assertContains(output, """
            export interface Event_Input {
                note?: string;
                timestamp: Instant;
            }
        """.trimIndent())

        // Never a hint of trying to split or expand the foreign type itself.
        assertFalse(output.contains("Instant_Input"))
    }

    @Test
    fun `a discriminated union where only one member needs splitting gets a consistent Input union alias`() {
        val api = ApiDefinition()

        val circle = ClassDefinition(ApiTypeName("Circle"))
        circle.addProperty(PropertyDefinition("radius", ApiType.OptionalOnInput(ApiType.Primitive.FLOAT)))

        val square = ClassDefinition(ApiTypeName("Square"))
        square.addProperty(PropertyDefinition("side", ApiType.Primitive.FLOAT))

        val union = DiscriminatedUnionDefinition(ApiTypeName("Shape"), "type")
        union.addType("circle", circle)
        union.addType("square", square)

        api.addDiscriminatedUnion(union)

        val output = generate(api)

        assertContains(output, "export type Shape = Shape_Circle | Shape_Square;")
        assertContains(output, "export type Shape_Input = Shape_Circle_Input | Shape_Square;")

        assertContains(output, """
            export interface Shape_Circle_Input extends Circle_Input {
                type: 'circle';
            }
        """.trimIndent())
    }

    private fun generate(api: ApiDefinition): String {
        val settings = TranslationSettings()
        val generator = TypeScriptES6Generator(api, settings)
        generator.writeApi()
        return generator.output
    }
}
