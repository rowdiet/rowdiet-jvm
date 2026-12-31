import org.gradle.plugin.compatibility.compatibility

plugins {
    `java-gradle-plugin`
    alias(libs.plugins.plugin.publish)
}

dependencies {
    implementation(project(":rowdiet-jvm"))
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
