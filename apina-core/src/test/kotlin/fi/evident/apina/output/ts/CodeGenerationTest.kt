package fi.evident.apina.output.ts

import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.reader.TestClassMetadataLoader
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.spring.SpringModelReader
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Test
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import kotlin.test.assertContains
import kotlin.test.assertFalse

class CodeGenerationTest {

    @Serializable
    class Employee(
        @Suppress("unused") val name: String,
        @Suppress("unused") val nicknames: List<String?>,
        @Suppress("unused") @EncodeDefault val title: String = "Engineer"
    )

    @Serializable
    class Department(@Suppress("unused") val name: String)

    @Suppress("unused", "RedundantNullableReturnType")
    @RestController
    class EmployeeController {

        @GetMapping("/required-employee")
        fun findRequiredEmployee(): Employee = error("dummy")

        @GetMapping("/optional-employee")
        fun findOptionalEmployee(): Employee? = error("dummy")

        @DeleteMapping("/employee")
        fun deleteEmployee(): ResponseEntity<Unit> = error("dummy")
    }

    private val output = generate()

    @Test
    fun `required result type`() {
        assertContains(output, """
            findRequiredEmployee(): Promise<Employee>
        """.trimIndent())
    }

    @Test
    fun `nullable result type`() {
        assertContains(output, """
            findOptionalEmployee(): Promise<Employee | null>
        """.trimIndent())
    }

    @Test
    fun `void endpoint does not emit a responseType`() {
        assertContains(output, """
            deleteEmployee(): Promise<void>
        """.trimIndent())

        val methodBody = output.substringAfter("deleteEmployee(")
            .substringAfter("return this.context.request(")
            .substringBefore(");")

        assertFalse(methodBody.contains("responseType"), "generated void endpoint should not declare a responseType: $methodBody")
    }

    @Test
    fun `array of nullable element type`() {
        assertContains(output, """
            nicknames: (string | null)[];
        """.trimIndent())
    }

    @Test
    fun `property with EncodeDefault generates an Input variant with the property made optional`() {
        assertContains(output, """
            export interface Employee {
                name: string;
                nicknames: (string | null)[];
                title: string;
            }
        """.trimIndent())

        assertContains(output, """
            export interface Employee_Input {
                name: string;
                nicknames: (string | null)[];
                title?: string;
            }
        """.trimIndent())
    }

    private fun generate(): String {
        val settings = TranslationSettings()
        val model = JavaModel(TestClassMetadataLoader().apply {
            loadClassesFromInheritanceTree<EmployeeController>()
            loadClassesFromInheritanceTree<Employee>()
            loadClassesFromInheritanceTree<Department>()
            loadClassesFromInheritanceTree<GetMapping>()
            loadClassesFromInheritanceTree<DeleteMapping>()
            loadClassesFromInheritanceTree<RequestParam>()
            loadClassesFromInheritanceTree<ResponseEntity<*>>()
        })

        val api = SpringModelReader.readApiDefinition(model, settings)
        val generator = TypeScriptES6Generator(api, settings)
        generator.writeApi()
        return generator.output
    }
}
