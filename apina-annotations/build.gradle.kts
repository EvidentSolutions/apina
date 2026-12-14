plugins {
    `java-library`
    alias(libs.plugins.vanniktech.publish)
}

tasks.register<Jar>("sourcesJar") {
    dependsOn("classes")
    archiveClassifier.set("sources")
    from(sourceSets.main.get().allSource)
}

tasks.register<Jar>("javadocJar") {
    dependsOn(tasks.javadoc)
    archiveClassifier.set("javadoc")
    from(tasks.javadoc.get().destinationDir)
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    signAllPublications()

    coordinates(
        groupId = "fi.evident.apina",
        artifactId = "apina-annotations",
        version = project.version as String
    )

    pom {
        name.set("apina-annotations")
        description.set("Annotations for configuring Apina TypeScript/Swift client generation")
        url.set("https://github.com/evidentsolutions/apina")

        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
            }
        }

        developers {
            developer {
                id.set("komu")
                name.set("Juha Komulainen")
            }
        }

        scm {
            connection.set("scm:git:git@github.com:evidentsolutions/apina.git")
            developerConnection.set("scm:git:git@github.com:evidentsolutions/apina.git")
            url.set("https://github.com/evidentsolutions/apina")
        }
    }
}
