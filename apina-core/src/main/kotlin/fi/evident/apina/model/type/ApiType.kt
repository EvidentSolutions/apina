package fi.evident.apina.model.type

import fi.evident.apina.model.settings.OptionalTypeMode
import fi.evident.apina.output.ts.toTypeScript

sealed interface ApiType {

    fun unwrapNullable(): ApiType = this
    fun nullable(): Nullable = Nullable(this)
    fun toDescription() = toTypeScript(OptionalTypeMode.NULL) // arbitrary selection, but works for us

    abstract override fun equals(other: Any?): Boolean
    abstract override fun hashCode(): Int

    data class Array(val elementType: ApiType) : ApiType

    data class BlackBox(val name: ApiTypeName) : ApiType

    data class Class(val name: ApiTypeName, val typeArguments: List<ApiType> = emptyList()) : ApiType, Comparable<Class> {

        constructor(name: String, typeArguments: List<ApiType> = emptyList()) : this(ApiTypeName(name), typeArguments)

        override fun compareTo(other: Class) = name.compareTo(other.name)
    }

    data class Variable(val name: String) : ApiType

    data class Dictionary(val valueType: ApiType) : ApiType

    data class Nullable(val type: ApiType) : ApiType {
        override fun unwrapNullable() = type
        override fun nullable(): Nullable = this
    }

    /** Marks a property that is optional when reading, but always present when writing. */
    data class OptionalOnInput(val type: ApiType) : ApiType

    enum class Primitive : ApiType {

        ANY, STRING, BOOLEAN, INTEGER, FLOAT, VOID;

        override fun toString() = name.lowercase()

        companion object {

            fun forName(name: String): ApiType = valueOf(name.uppercase())
        }
    }
}
