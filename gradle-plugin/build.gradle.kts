import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.plugin.compatibility.compatibility

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-gradle-plugin`
    alias(libs.plugins.plugin.publish)
}

group = "dev.rowdiet"
version = "0.1.3"

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        freeCompilerArgs.add("-Xjdk-release=11")
        // The Kotlin inside Gradle compiles the convention plugins of a user. That of Gradle 8.8 cannot read a
        // library of a newer language version, nor a newer kotlin-stdlib.
        languageVersion = KotlinVersion.KOTLIN_2_0
        apiVersion = KotlinVersion.KOTLIN_2_0
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
}

dependencies {
    implementation(project(":core"))
    compileOnly(kotlin("stdlib"))
}

gradlePlugin {
    website = "https://github.com/rowdiet/rowdiet-jvm"
    vcsUrl = "https://github.com/rowdiet/rowdiet-jvm.git"
    plugins {
        create("rowdiet") {
            id = "dev.rowdiet.rowdiet"
            implementationClass = "dev.rowdiet.gradle.RowdietPlugin"
            displayName = "rowdiet: a column order linter for Postgres migrations"
            description = "Finds the columns that a Postgres migration puts in a wasteful order, " +
                "and says which ones to move."
            tags = listOf("postgres", "migration", "flyway", "linter", "database", "alignment")
            compatibility {
                features {
                    configurationCache = true
                }
            }
        }
    }
}

publishing {
    publications {
        withType<MavenPublication>().configureEach {
            pom {
                licenses {
                    license {
                        name = "MIT License"
                        url = "https://opensource.org/licenses/MIT"
                        distribution = "repo"
                    }
                    license {
                        name = "Apache License 2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0"
                        distribution = "repo"
                    }
                }
            }
        }
    }
}

val functionalTest: SourceSet = sourceSets.create("functionalTest")

gradlePlugin.testSourceSets(functionalTest)

dependencies {
    "functionalTestImplementation"(platform(libs.junit.bom))
    "functionalTestImplementation"(libs.junit.jupiter)
    "functionalTestImplementation"(gradleTestKit())
    "functionalTestRuntimeOnly"(libs.junit.platform.launcher)
}

val functionalTestTask = tasks.register<Test>("functionalTest") {
    description = "Runs TestKit functional tests."
    group = "verification"
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    useJUnitPlatform()
    // Fixture builds must not inherit the real CI's GitHub context: a fixture rowdietCheck
    // failure would otherwise annotate rowdiet-jvm's own run.
    // Tests that exercise the GitHub output set their own environment explicitly.
    environment("GITHUB_ACTIONS", "false")
}

tasks.check {
    dependsOn(functionalTestTask)
}
