package fi.evident.apina.spring

import fi.evident.apina.ApinaException

class DuplicateClassNameException(name1: String, name2: String) :
    ApinaException("Translating classes with same simple names is not supported. Conflicting classes: $name1 vs. $name2")
