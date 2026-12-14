package fi.evident.apina.model

import fi.evident.apina.ApinaException
import fi.evident.apina.model.type.ApiType
import fi.evident.apina.model.type.ApiTypeName
import java.util.*

class DiscriminatedUnionDefinition(
    val type: ApiTypeName,
    val discriminator: String,
    val typeVariables: List<String> = emptyList(),
) {

    private val _members = TreeSet<Member>(compareBy { it.discriminator })

    val members: Set<Member>
        get() = _members

    fun addType(discriminator: String, type: ClassDefinition, typeArguments: List<ApiType> = emptyList()) {
        if (_members.any { it.discriminator == discriminator })
            throw ApinaException("Tried to add duplicated case '$discriminator' to discriminated union '${this.type}'")
        _members.add(Member(discriminator, type, typeArguments))
    }

    override fun toString() = type.toString()

    class Member(
        val discriminator: String,
        val classDefinition: ClassDefinition,
        val typeArguments: List<ApiType>
    )
}
