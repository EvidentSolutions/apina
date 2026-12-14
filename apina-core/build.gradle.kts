import org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21

plugins {
    java
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.shadow)
}

repositories {
    mavenCentral()
}

dependencies {
    shadow(kotlin("stdlib"))
    shadow(libs.slf4j)
    shadow(libs.kotlin.metadata)
    shadow(project(":apina-annotations"))
    implementation(libs.asm)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlin.metadata)
    testImplementation(libs.jackson.annotations)
    testImplementation(project(":apina-annotations"))
    testImplementation(libs.spring.web)
    testImplementation(libs.spring.data.commons)
    testImplementation(libs.hamcrest)
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.kotlinx.serialization.core)
    testRuntimeOnly(libs.junit.jupiter.engine)
}

tasks.compileTestJava {
    sourceCompatibility = "21"
    targetCompatibility = "21"
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion = JavaLanguageVersion.of(21)
    })
}

tasks.compileTestKotlin {
    compilerOptions {
        jvmTarget = JVM_21
    }
}

tasks.test {
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(21)
    })
}

tasks.shadowJar {
    archiveBaseName.set("apina-core")
    archiveAppendix.set("")
    archiveClassifier.set("")
    duplicatesStrategy = DuplicatesStrategy.FAIL
    relocate("org.objectweb.asm", "fi.evident.apina.libs.org.objectweb.asm")
    dependencies {
        include(dependency(libs.asm.get()))
    }
}

tasks.jar {
    archiveClassifier.set("plain")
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
        artifactId = "apina-core",
        version = project.version as String
    )

    pom {
        name.set("apina-core")
        description.set("Tool for creating TypeScript client code from Spring controllers and Jackson classes")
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
