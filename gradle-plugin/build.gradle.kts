import org.jetbrains.kotlin.gradle.dsl.JvmTarget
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
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
}

dependencies {
    implementation(project(":core"))
}

gradlePlugin {
    website = "https://github.com/rowdiet/rowdiet-jvm"
    vcsUrl = "https://github.com/rowdiet/rowdiet-jvm.git"
    plugins {
        create("rowdiet") {
            id = "dev.rowdiet.rowdiet"
            implementationClass = "dev.rowdiet.gradle.RowdietPlugin"
            displayName = "rowdiet — Postgres migration padding linter"
            description = "Gates avoidable alignment padding (column-tetris) in Postgres migration DDL, " +
                "with a freeze-known-debt baseline for brownfield adoption."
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

// Backends injected into the TestKit plugin classpath only — production consumers opt into
// pg-exact by adding dev.rowdiet:rowdiet-jvm-pgexact to their build classpath themselves.
val functionalTestBackends: Configuration by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    "functionalTestImplementation"(platform(libs.junit.bom))
    "functionalTestImplementation"(libs.junit.jupiter)
    "functionalTestImplementation"(gradleTestKit())
    "functionalTestRuntimeOnly"(libs.junit.platform.launcher)
    functionalTestBackends(project(":pgexact"))
}

tasks.pluginUnderTestMetadata {
    pluginClasspath.from(functionalTestBackends)
}

val functionalTestTask = tasks.register<Test>("functionalTest") {
    description = "Runs TestKit functional tests."
    group = "verification"
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    useJUnitPlatform()
    // Fixture builds must not inherit the real CI's GitHub context: a fixture rowdietCheck
    // failure would otherwise annotate rowdiet-jvm's own run and append to its job summary.
    // Tests that exercise the GitHub output set their own environment explicitly.
    environment("GITHUB_ACTIONS", "false")
    environment.remove("GITHUB_STEP_SUMMARY")
}

tasks.check {
    dependsOn(functionalTestTask)
}
