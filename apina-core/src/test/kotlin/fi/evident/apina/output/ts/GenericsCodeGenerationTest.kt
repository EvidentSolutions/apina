package fi.evident.apina.output.ts

import fi.evident.apina.java.model.JavaModel
import fi.evident.apina.java.reader.TestClassMetadataLoader
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.spring.SpringModelReader
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Test
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import kotlin.test.assertContains
import kotlin.test.assertEquals

class GenericsCodeGenerationTest {

    @Serializable
    class Employee(@Suppress("unused") val name: String)

    @Serializable
    class Department(@Suppress("unused") val name: String)

    @Serializable
    class ResultPage<T>(
        @Suppress("unused") val rows: List<T>,
        @Suppress("unused") val pageNumber: Int,
        @Suppress("unused") val totalPages: Int
    )

    class Box<T>(
        val field: T
    )

    @Serializable
    class BoxUser(
        val stringBox: Box<String>,
        val nullableStringBox: Box<String?>,
    )

    class JacksonBoxUser(
        val stringBox: Box<String>,
        val nullableStringBox: Box<String?>,
    )

    @Suppress("unused")
    @RestController
    class EmployeeController {

        @GetMapping("/employees")
        fun findEmployees(@RequestParam page: Int): ResultPage<Employee> = error("dummy")

        @GetMapping("/departments")
        fun findDepartments(): ResultPage<Department> = error("dummy")

        @GetMapping("/boxes")
        fun findBoxedNullableString(): Box<String?> = error("dummy")

        @GetMapping("/box-user")
        fun findBoxUser(): BoxUser = error("dummy")

        @GetMapping("/jacksonbox-user")
        fun findJacksonBoxUser(): JacksonBoxUser = error("dummy")
    }

    private val output = generate()

    @Test
    fun `generic class is written with its type parameter`() {
        assertContains(output, "export interface ResultPage<T> {", message = "output has generic interface")
        assertContains(output, "rows: T[];", message = "field referring to the class's own type variable is rendered as the bare type parameter")
        assertContains(output, "pageNumber: number;")
    }

    @Test
    fun `there is only one shared ResultPage interface, not one per instantiation`() {
        assertEquals(1, Regex("export interface ResultPage<").findAll(output).count())
        assertContains(output, "export interface Employee {")
        assertContains(output, "export interface Department {")
    }

    @Test
    fun `endpoint signatures use the instantiated generic type`() {
        assertContains(output, "findEmployees(page: number): Promise<ResultPage<Employee>>", message = "method uses instantiated type")
        assertContains(output, "findDepartments(): Promise<ResultPage<Department>>", message = "method uses instantiated type")
    }

    @Test
    fun `response type descriptors carry type arguments`() {
        assertContains(output, "'responseType': ['ResultPage', ['Employee']]", message = "descriptor for ResultPage<Employee>")
        assertContains(output, "'responseType': ['ResultPage', ['Department']]", message = "descriptor for ResultPage<Department>")
    }

    @Test
    fun `generic class gets a generic serializer registration`() {
        assertContains(output, "registerGenericClassSerializer<ResultPage<any>>('ResultPage', (arg0: Serializer) => ({")
        assertContains(output, "'rows': ['[]', arg0]", message = "the rows field descriptor refers to the argument serializer directly")
    }

    @Test
    fun `nullable types inside boxes are preserved for return types`() {
        assertContains(output, "findBoxedNullableString(): Promise<Box<string | null>>")
    }

    @Test
    fun `nullable types inside boxes are preserved for kotlin serialization`() {
        assertContains(
            output, """
            export interface BoxUser {
                nullableStringBox: Box<string | null>;
                stringBox: Box<string>;
            }
        """.trimIndent()
        )
    }

    @Test
    fun `nullable types inside boxes are preserved for jackson`() {
        assertContains(output, """
            export interface JacksonBoxUser {
                nullableStringBox: Box<string | null>;
                stringBox: Box<string>;
            }
        """.trimIndent())
    }

    private fun generate(): String {
        val settings = TranslationSettings()
        val model = JavaModel(TestClassMetadataLoader().apply {
            loadClassesFromInheritanceTree<EmployeeController>()
            loadClassesFromInheritanceTree<ResultPage<*>>()
            loadClassesFromInheritanceTree<Employee>()
            loadClassesFromInheritanceTree<Department>()
            loadClassesFromInheritanceTree<GetMapping>()
            loadClassesFromInheritanceTree<RequestParam>()
            loadClassesFromInheritanceTree<Box<*>>()
            loadClassesFromInheritanceTree<BoxUser>()
            loadClassesFromInheritanceTree<JacksonBoxUser>()
        })

        val api = SpringModelReader.readApiDefinition(model, settings)
        val generator = TypeScriptES6Generator(api, settings)
        generator.writeApi()
        return generator.output
    }
}
