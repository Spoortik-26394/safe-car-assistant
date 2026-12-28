import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies { testImplementation(kotlin("test")) }

application { mainClass.set("carassistant.MainKt") }

tasks.test { useJUnitPlatform() }

tasks.named<JavaExec>("run") {
    standardInput = System.`in`
    workingDir = rootDir // so it finds local.properties
}
