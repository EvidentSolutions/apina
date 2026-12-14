import org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.vanniktech.publish) apply false
}

configure(allprojects) {
    group = "fi.evident.apina"
    version = project.findProperty("projectVersion") as String? ?: "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }

    tasks.withType<KotlinCompilationTask<*>> {
        compilerOptions {
            languageVersion = KOTLIN_2_3
            apiVersion = KOTLIN_2_3
        }
    }

    tasks.withType<KotlinCompile> {
        compilerOptions {
            jvmTarget = JVM_21
        }
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }
}

tasks.register("publish") {
    group = "publishing"
    description = "Publishes all artifacts"

    dependsOn(tasks.getByPath(":apina-gradle:publishPlugins"))
    dependsOn(tasks.getByPath(":apina-annotations:publish"))
    dependsOn(tasks.getByPath(":apina-core:publish"))
    dependsOn(tasks.getByPath(":apina-cli:publish"))
}
