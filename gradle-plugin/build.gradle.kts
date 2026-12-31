import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.gradle.plugin.compatibility.compatibility

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-gradle-plugin`
    alias(libs.plugins.plugin.publish)
}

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

dependencies {
    implementation(project(":rowdiet-jvm"))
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
