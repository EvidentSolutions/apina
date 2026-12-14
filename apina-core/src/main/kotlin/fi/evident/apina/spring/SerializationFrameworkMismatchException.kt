package fi.evident.apina.spring

import fi.evident.apina.ApinaException
import fi.evident.apina.model.settings.SerializationFramework

class SerializationFrameworkMismatchException(className: String, actual: SerializationFramework, enforced: SerializationFramework) : ApinaException(
    "Class $className would be translated using $actual, but $enforced is enforced. " +
        "If this is intentional, annotate the class with @ApinaIgnoreEnforcedFramework."
)
