package fi.evident.apina.output.ts

import fi.evident.apina.model.*
import fi.evident.apina.model.parameters.EndpointParameter
import fi.evident.apina.model.settings.EnumMode
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED
import fi.evident.apina.model.settings.NestedClassNameMode.QUALIFIED_DISCRIMINATED_UNIONS
import fi.evident.apina.model.settings.NestedClassNameMode.UNQUALIFIED
import fi.evident.apina.model.settings.OptionalTypeMode
import fi.evident.apina.model.settings.TranslationSettings
import fi.evident.apina.model.settings.TypeWriteMode
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import fi.evident.apina.output.common.RawCode
import fi.evident.apina.utils.readResourceAsString
import java.lang.String.format

/**
 * Whether a type reference is being rendered for a request (caller-supplied) or
 * response (server-supplied) position. Only matters for a class reachable from an
 * [ApiType.OptionalOnInput] property, where the two positions diverge; see
 * [AbstractTypeScriptGenerator.classesNeedingInputVariant].
 */
private enum class Direction { INPUT, OUTPUT }

internal abstract class AbstractTypeScriptGenerator(
    val api: ApiDefinition,
    val settings: TranslationSettings,
    private val resultFunctor: ResultFunctor,
    private val classDecorator: String,
    private val platformRuntimeCodePath: String,
    private val platformSpecificImports: Map<String, List<ImportDefinition>> = emptyMap()
) {

    private val out = TypeScriptWriter()

    val output: String
        get() = out.output

    fun writeApi() {
        writeHeader()
        writeImports()
        writeTypes()
        writeResource("typescript/runtime-common.ts")
        writeResource(platformRuntimeCodePath)
        writeEndpoints(api.endpointGroups)
        writeApinaConfig()
    }

    private fun writeHeader() {
        // The project using our generated code might generate the code to directory where
        // it's checked by TSLint and we don't know what settings are used so just disable
        // TSLint for the whole file.
        out.writeLine("/* tslint:disable */")
    }

    private fun writeImports() {
        val imports = settings.imports

        if (imports.isNotEmpty()) {
            for (anImport in imports)
                out.writeImport(anImport.moduleName, anImport.types.map { ImportDefinition(it) })

            out.writeLine()
        }

        if (platformSpecificImports.isNotEmpty()) {
            for ((module, imps) in platformSpecificImports)
                out.writeImport(module, imps)

            out.writeLine()
        }

        if (settings.reexportImports && imports.isNotEmpty()) {
            for (anImport in imports)
                out.writeExport(anImport.types.map { it.name })

            out.writeLine()
        }
    }

    private fun writeTypes() {

        for (type in settings.brandedPrimitiveTypes)
            out.writeLine("export type ${type.brandedType.name} = Branded<${type.implementationType.toTypeScript()}, '${type.brandedType.name}'>;")

        for (type in api.allBlackBoxClasses)
            out.writeLine("export type ${type.name} = {};")

        for ((alias, target) in api.typeAliases)
            out.writeLine("export type ${alias.name} = ${target.toTypeScript()};")

        out.writeLine()

        for (enumDefinition in api.enumDefinitions)
            writeEnum(enumDefinition)

        out.writeLine()

        val classDefinitionWriter = when (settings.typeWriteMode) {
            TypeWriteMode.CLASS -> out::writeExportedClass
            TypeWriteMode.INTERFACE -> out::writeExportedInterface
        }

        for (classDefinition in api.structuralTypeDefinitions) {
            val typeParams = classDefinition.typeVariables.formatTypeParams()
            writeClassBody(classDefinitionWriter, classDefinition.type.name + typeParams, classDefinition, Direction.OUTPUT)

            if (classDefinition.type in classesNeedingInputVariant)
                writeClassBody(classDefinitionWriter, classDefinition.type.name + "_Input" + typeParams, classDefinition, Direction.INPUT)
        }

        for (definition in api.discriminatedUnionDefinitions)
            writeDiscriminatedUnion(definition)
    }

    private fun writeClassBody(
        classDefinitionWriter: (String, () -> Unit) -> Unit,
        name: String,
        classDefinition: ClassDefinition,
        direction: Direction
    ) {
        classDefinitionWriter(name) {
            for (property in classDefinition.properties)
                when {
                    property.type is ApiType.OptionalOnInput && direction == Direction.INPUT ->
                        out.writeLine("${property.name}?: ${property.type.type.toTypeScript(direction)};")

                    property.type is ApiType.OptionalOnInput ->
                        out.writeLine("${property.name}: ${property.type.type.toTypeScript(direction)};")

                    settings.optionalTypeMode == OptionalTypeMode.UNDEFINED && property.type is ApiType.Nullable ->
                        out.writeLine("${property.name}?: ${property.type.type.toTypeScript(direction)};")

                    else ->
                        out.writeLine("${property.name}: ${property.type.toTypeScript(direction)};")
                }
        }
    }

    /**
     * Classes (including discriminated union members, and discriminated unions
     * themselves) that need a second, `_Input`-suffixed TypeScript declaration: either
     * because they directly have an [ApiType.OptionalOnInput] property, or because they
     * reference (directly, through an array/dictionary, or through a type argument)
     * another class that does. Everything else keeps exactly one declaration, used for
     * both request and response positions, as before this distinction existed.
     */
    private val classesNeedingInputVariant: Set<ApiTypeName> by lazy {
        val needsInput = mutableSetOf<ApiTypeName>()

        fun referencesAffectedType(type: ApiType): Boolean = when (type) {
            is ApiType.OptionalOnInput -> true
            is ApiType.Nullable -> referencesAffectedType(type.type)
            is ApiType.Array -> referencesAffectedType(type.elementType)
            is ApiType.Dictionary -> referencesAffectedType(type.valueType)
            is ApiType.Class -> type.name in needsInput || type.typeArguments.any { referencesAffectedType(it) }
            is ApiType.Variable, is ApiType.BlackBox, is ApiType.Primitive -> false
        }

        var changed = true
        while (changed) {
            changed = false

            for (classDefinition in api.structuralTypeDefinitions)
                if (classDefinition.type !in needsInput && classDefinition.properties.any { referencesAffectedType(it.type) }) {
                    needsInput += classDefinition.type
                    changed = true
                }

            for (union in api.discriminatedUnionDefinitions)
                if (union.type !in needsInput && union.members.any { it.classDefinition.type in needsInput }) {
                    needsInput += union.type
                    changed = true
                }
        }

        needsInput
    }

    private fun writeEnum(enumDefinition: EnumDefinition) {
        val typeName = enumDefinition.type.name
        val constants = enumDefinition.constants
        out.writeLine(
            when (settings.enumMode) {
                EnumMode.DEFAULT ->
                    format("export enum %s { %s }", typeName, constants.joinToString(", ") { "$it = \"$it\"" })

                EnumMode.STRING_UNION ->
                    format("export type %s = %s;", typeName, constants.joinToString(" | ") { "\"$it\"" })

                EnumMode.INT_ENUM ->
                    format("export enum %s { %s }", typeName, constants.joinToString(", "))
            }
        )
    }

    private fun writeDiscriminatedUnion(definition: DiscriminatedUnionDefinition) {
        // First individual members of the union...
        for (member in definition.members) {
            val typeName = discriminatedUnionMemberType(definition.type, member.classDefinition)
            val typeParams = member.classDefinition.typeVariables.formatTypeParams()
            out.writeBlock("export interface $typeName$typeParams extends ${member.classDefinition.type.name}$typeParams") {
                out.writeLine("${definition.discriminator}: '${member.discriminator}';")
            }
            out.writeLine()

            if (member.classDefinition.type in classesNeedingInputVariant) {
                out.writeBlock("export interface ${typeName}_Input$typeParams extends ${member.classDefinition.type.name}_Input$typeParams") {
                    out.writeLine("${definition.discriminator}: '${member.discriminator}';")
                }
                out.writeLine()
            }
        }

        // ...then the union itself
        writeDiscriminatedUnionAlias(definition, Direction.OUTPUT)

        if (definition.type in classesNeedingInputVariant)
            writeDiscriminatedUnionAlias(definition, Direction.INPUT)
    }

    private fun writeDiscriminatedUnionAlias(definition: DiscriminatedUnionDefinition, direction: Direction) {
        val unionTypeParams = definition.typeVariables.formatTypeParams()
        val nameSuffix = if (direction == Direction.INPUT) "_Input" else ""
        val members = definition.members.map { member ->
            val memberArgs = definition.memberTypeArgumentsInTermsOfUnion(member)
            val memberTypeArgs = memberArgs.formatTypeParams { it.toTypeScript(direction) }
            val memberSuffix = if (direction == Direction.INPUT && member.classDefinition.type in classesNeedingInputVariant) "_Input" else ""
            discriminatedUnionMemberType(definition.type, member.classDefinition) + memberSuffix + memberTypeArgs
        }
        out.writeLine("export type ${definition.type.name}$nameSuffix$unionTypeParams = ${members.joinToString(" | ")};")
        out.writeLine()
    }

    private fun DiscriminatedUnionDefinition.memberTypeArgumentsInTermsOfUnion(member: DiscriminatedUnionDefinition.Member): List<ApiType> {
        val union = this
        return member.classDefinition.typeVariables.map { memberVar ->
            val unionIndex = member.typeArguments.indexOf(ApiType.Variable(memberVar))
            if (unionIndex >= 0) ApiType.Variable(union.typeVariables[unionIndex]) else ApiType.Primitive.ANY
        }
    }

    private fun writeEnumSerializer(enumDefinition: EnumDefinition) {
        when (settings.enumMode) {
            EnumMode.INT_ENUM -> {
                val enumName = enumDefinition.type.name
                out.write("this.registerEnumSerializer(").writeValue(enumName).write(", ").write(enumName)
                    .writeLine(");")
            }

            EnumMode.DEFAULT, EnumMode.STRING_UNION ->
                writeIdentitySerializer(enumDefinition.type)
        }
    }

    private fun writeIdentitySerializer(type: ApiTypeName) {
        out.write("this.registerIdentitySerializer(").writeValue(type.name).writeLine(");")
    }

    private fun writeApinaConfig() {
        out.writeBlock("export class ApinaConfig extends ApinaConfigBase") {
            out.writeBlock("constructor()") {
                out.writeLine("super();")
                out.writeLine()

                writeSerializerDefinitions()
            }
        }
    }

    private fun writeSerializerDefinitions() {
        for (type in settings.brandedPrimitiveTypes)
            writeIdentitySerializer(type.brandedType)

        for (aliasedType in api.typeAliases.keys)
            writeIdentitySerializer(aliasedType)

        for (unknownType in api.allBlackBoxClasses)
            writeIdentitySerializer(unknownType)

        out.writeLine()

        for (enumDefinition in api.enumDefinitions)
            writeEnumSerializer(enumDefinition)

        out.writeLine()

        for (classDefinition in api.structuralTypeDefinitions) {
            val typeName = classDefinition.type.name
            val typeVariables = classDefinition.typeVariables

            if (typeVariables.isEmpty()) {
                out.write("this.registerClassSerializer<$typeName>(").writeValue(typeName).write(", ")
                out.writeValue(classDefinition.properties.associate { it.name to typeDescriptor(it.type).toJs() })
                out.writeLine(");")
                out.writeLine()
            } else {
                val argNames = typeVariables.indices.map { "arg$it" }
                out.write("this.registerGenericClassSerializer<$typeName<${typeVariables.joinToString(", ") { "any" }}>>(")
                out.writeValue(typeName).write(", (${argNames.joinToString(", ") { "$it: Serializer" }}) => (")
                out.writeValue(classDefinition.properties.associate {
                    it.name to typeDescriptor(
                        it.type,
                        typeVariables,
                        argNames
                    ).toJs()
                })
                out.write(")")
                out.writeLine(");")
                out.writeLine()
            }
        }

        for (definition in api.discriminatedUnionDefinitions) {
            val typeName = definition.type.name
            val typeVariables = definition.typeVariables

            if (typeVariables.isEmpty()) {
                out.write("this.registerDiscriminatedUnionSerializer<$typeName>(")
                out.writeValue(typeName).write(", ")
                out.writeValue(definition.discriminator).write(", ")
                out.writeValue(definition.members.associate { it.discriminator to typeDescriptor(ApiType.Class(it.classDefinition.type)).toJs() })
                out.writeLine(");")
                out.writeLine()
            } else {
                val argNames = typeVariables.indices.map { "arg$it" }
                out.write("this.registerGenericDiscriminatedUnionSerializer<$typeName<${typeVariables.joinToString(", ") { "any" }}>>(")
                out.writeValue(typeName).write(", ")
                out.writeValue(definition.discriminator).write(", (${argNames.joinToString(", ") { "$it: Serializer" }}) => (")
                out.writeValue(definition.members.associate { member ->
                    val memberArgs = definition.memberTypeArgumentsInTermsOfUnion(member)
                    member.discriminator to typeDescriptor(ApiType.Class(member.classDefinition.type, memberArgs), typeVariables, argNames).toJs()
                })
                out.write(")")
                out.writeLine(");")
                out.writeLine()
            }
        }
    }

    private fun writeResource(path: String) {
        out.write(readResourceAsString(path))
        out.writeLine()
    }

    private fun writeEndpoints(endpointGroups: Collection<EndpointGroup>) {
        for (endpointGroup in endpointGroups) {
            if (classDecorator.isNotBlank()) {
                out.writeLine(classDecorator)
            }
            out.writeBlock("export class ${endpointGroup.name}Endpoint") {

                out.writeBlock("constructor(private readonly context: ApinaEndpointContext)") { }

                for (endpoint in endpointGroup.endpoints) {
                    writeEndpoint(endpoint)
                    out.writeLine().writeLine()

                    if (endpoint.generateUrlMethod) {
                        writeUrlEndpoint(endpoint)
                        out.writeLine().writeLine()
                    }
                }
            }
        }
    }

    private fun writeEndpoint(endpoint: Endpoint) {
        val parameters = parameterListCode(endpoint.parameters)
        val resultType = endpoint.responseBody?.let { qualifiedTypeName(it, Direction.OUTPUT) } ?: "void"
        val signature = "${endpoint.name}($parameters): ${resultFunctor.apply(resultType)}"

        out.write(signature).write(" ").writeBlock {
            out.write("return this.context.request(").writeValue(createConfig(endpoint)).writeLine(");")
        }
    }

    private fun writeUrlEndpoint(endpoint: Endpoint) {
        val parameters = parameterListCode(endpoint.urlParameters)
        val signature = "${endpoint.name}Url($parameters): string"

        out.write(signature).write(" ").writeBlock {
            out.write("return this.context.url(").writeValue(createConfig(endpoint, onlyUrl = true)).writeLine(");")
        }
    }

    private fun qualifiedTypeName(type: ApiType, direction: Direction): String = when {
        type is ApiType.Nullable -> when (settings.optionalTypeMode) {
            OptionalTypeMode.UNDEFINED -> qualifiedTypeName(type.type, direction) + " | undefined"
            OptionalTypeMode.NULL -> qualifiedTypeName(type.type, direction) + " | null"
        }

        type is ApiType.Primitive -> type.toTypeScript()
        type is ApiType.Array -> arrayTypeScript(type.elementType, qualifiedTypeName(type.elementType, direction))
        settings.isImportedOrBrandedType(ApiTypeName(type.toTypeScript(direction))) -> type.toTypeScript(direction)
        else -> type.toTypeScript(direction)
    }

    private fun discriminatedUnionMemberType(unionType: ApiTypeName, memberType: ClassDefinition): String =
        when (settings.nestedClassNameMode) {
            UNQUALIFIED -> // Legacy mode: use UnionType_MemberType naming
                "${unionType.name}_${memberType.type.name}"

            QUALIFIED, QUALIFIED_DISCRIMINATED_UNIONS ->
                // New modes: use MemberType_Tagged naming (since member is already qualified)
                "${memberType.type.name}_Tagged"
        }

    private fun parameterListCode(parameters: List<EndpointParameter>): String {
        val firstOptionalIndex = parameters.indexOfLast { it.type !is ApiType.Nullable } + 1

        return parameters.withIndex().joinToString(", ") { (index, p) ->
            if (p.type is ApiType.Nullable) {
                val type = qualifiedTypeName(p.type.type, Direction.INPUT)
                if (index >= firstOptionalIndex)
                    "${p.name}?: $type | null"
                else
                    "${p.name}: $type | null | undefined"
            } else {
                "${p.name}: ${qualifiedTypeName(p.type, Direction.INPUT)}"
            }
        }
    }

    private fun typeDescriptor(
        type: ApiType,
        ownTypeVariables: List<String> = emptyList(),
        argNames: List<String> = emptyList()
    ): TypeDescriptor = when (type) {
        is ApiType.Array -> TypeDescriptor("[]", listOf(typeDescriptor(type.elementType, ownTypeVariables, argNames)))
        is ApiType.Dictionary -> TypeDescriptor(
            "{}",
            listOf(typeDescriptor(type.valueType, ownTypeVariables, argNames))
        )

        is ApiType.BlackBox -> TypeDescriptor(type.name.name)
        is ApiType.Class -> TypeDescriptor(
            type.name.name,
            type.typeArguments.map { typeDescriptor(it, ownTypeVariables, argNames) })

        is ApiType.Variable -> {
            val index = ownTypeVariables.indexOf(type.name)
            if (index >= 0) TypeDescriptor.rawArgumentReference(argNames[index]) else TypeDescriptor(type.name)
        }

        is ApiType.Nullable -> typeDescriptor(type.type, ownTypeVariables, argNames)
        is ApiType.OptionalOnInput -> typeDescriptor(type.type, ownTypeVariables, argNames)
        is ApiType.Primitive -> TypeDescriptor(type.toTypeScript())
    }

    private fun createConfig(endpoint: Endpoint, onlyUrl: Boolean = false): Map<String, Any> = buildMap {
        put("uriTemplate", endpoint.uriTemplate.toString())

        if (!onlyUrl)
            put("method", endpoint.method.toString())

        val pathVariables = endpoint.pathVariables
        if (pathVariables.isNotEmpty())
            put("pathVariables", pathVariables.associate { it.pathVariable to serialize(it.name, it.type) })

        val requestParameters = endpoint.requestParameters
        if (requestParameters.isNotEmpty())
            put("requestParams", requestParameters.associate { it.queryParameter to serialize(it.name, it.type) })

        if (!onlyUrl) {
            endpoint.requestBody?.let { body ->
                put("requestBody", serialize(body.name, body.type.unwrapNullable()))
            }
            endpoint.responseBody?.let { body ->
                put("responseType", typeDescriptor(body).toJs())
            }
        }
    }

    /**
     * Returns TypeScript code to serialize `variable` of given `type`
     * to transfer representation.
     */
    private fun serialize(variable: String, type: ApiType): RawCode {
        val writer = TypeScriptWriter()
        writer.write("this.context.serialize($variable, ").writeValue(typeDescriptor(type).toJs()).write(")")
        return RawCode(writer.output)
    }

    private fun ApiType.toTypeScript(): String = toTypeScript(settings.optionalTypeMode)

    /**
     * Renders a type reference for use in input (request) or output (response)
     * position: a reference to a class in [classesNeedingInputVariant] is suffixed
     * with `_Input` when [direction] is [Direction.INPUT], picking out its generated
     * input-variant declaration; everything else (the common case) is rendered
     * exactly as it always was, with no suffix in either direction.
     */
    private fun ApiType.toTypeScript(direction: Direction): String = when (this) {
        is ApiType.Array -> arrayTypeScript(elementType, elementType.toTypeScript(direction))
        is ApiType.BlackBox -> name.name
        is ApiType.Class -> {
            val suffix = if (direction == Direction.INPUT && name in classesNeedingInputVariant) "_Input" else ""
            name.name + suffix + typeArguments.formatTypeParams { it.toTypeScript(direction) }
        }

        is ApiType.Variable -> name
        is ApiType.Dictionary -> "Record<string, ${valueType.toTypeScript(direction)}>"
        is ApiType.Nullable -> when (settings.optionalTypeMode) {
            OptionalTypeMode.UNDEFINED -> type.toTypeScript(direction) + " | undefined"
            OptionalTypeMode.NULL -> type.toTypeScript(direction) + " | null"
        }

        is ApiType.OptionalOnInput -> type.toTypeScript(direction)
        is ApiType.Primitive -> toTypeScript()
    }

    private class TypeDescriptor private constructor(
        private val name: String?,
        private val args: List<TypeDescriptor>,
        private val rawArgumentReference: String?
    ) {
        constructor(name: String, args: List<TypeDescriptor> = emptyList()) : this(name, args, null)

        /** Convert this descriptor to a form that can be serialized and processed by JS */
        fun toJs(): Any =
            rawArgumentReference?.let { RawCode(it) } ?: (listOf(name) + args.map { it.toJs() })

        companion object {
            fun rawArgumentReference(argName: String) = TypeDescriptor(null, emptyList(), argName)
        }
    }

    companion object {

        /**
         * When writing TypeScript, members of discriminated unions will produce
         * interface definitions, so we'll include them as logical class definitions
         * even though they are not in the model.
         */
        private val ApiDefinition.structuralTypeDefinitions: Collection<ClassDefinition>
            get() = classDefinitions + discriminatedUnionDefinitions
                .flatMap { du -> du.members }
                .map { it.classDefinition }
                .distinctBy { it.type }
                .sortedBy { it.type }

    }
}

internal class ImportDefinition(val name: String, val onlyType: Boolean = false) {
    constructor(type: ApiTypeName) : this(type.name, onlyType = true)

    fun code() = if (onlyType) "type $name" else name
}

internal fun ApiType.toTypeScript(optionalTypeMode: OptionalTypeMode): String = when (this) {
    is ApiType.Array -> arrayTypeScript(elementType, elementType.toTypeScript(optionalTypeMode))
    is ApiType.BlackBox -> name.name
    is ApiType.Class -> name.name + typeArguments.formatTypeParams { it.toTypeScript(optionalTypeMode) }
    is ApiType.Variable -> name
    is ApiType.Dictionary -> "Record<string, ${valueType.toTypeScript(optionalTypeMode)}>"
    is ApiType.Nullable -> when (optionalTypeMode) {
        OptionalTypeMode.UNDEFINED -> type.toTypeScript(optionalTypeMode) + " | undefined"
        OptionalTypeMode.NULL -> type.toTypeScript(optionalTypeMode) + " | null"
    }

    is ApiType.OptionalOnInput -> type.toTypeScript(optionalTypeMode)
    is ApiType.Primitive -> toTypeScript()
}

private fun arrayTypeScript(elementType: ApiType, elementTypeScript: String): String =
    if (elementType is ApiType.Nullable) "($elementTypeScript)[]" else "$elementTypeScript[]"

private fun ApiType.Primitive.toTypeScript(): String = when (this) {
    ApiType.Primitive.ANY -> "any"
    ApiType.Primitive.STRING -> "string"
    ApiType.Primitive.BOOLEAN -> "boolean"
    ApiType.Primitive.INTEGER -> "number"
    ApiType.Primitive.FLOAT -> "number"
    ApiType.Primitive.VOID -> "void"
}

private fun List<String>.formatTypeParams() = formatTypeParams { it }

private fun <T> List<T>.formatTypeParams(transform: (T) -> String) =
    takeIf { it.isNotEmpty() }?.joinToString(", ", "<", ">", transform = transform) ?: ""
