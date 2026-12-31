rootProject.name = "rowdiet-jvm-build"

include("rowdiet-jvm", "rowdiet-maven-plugin", "gradle-plugin")
project(":rowdiet-jvm").projectDir = file("core")
project(":rowdiet-maven-plugin").projectDir = file("maven-plugin")

dependencyResolutionManagement {
    repositories {
        ivy("https://github.com/rowdiet/rowdiet/releases/download") {
            patternLayout { artifact("v[revision]/[module]-v[revision]-wasip1.[ext]") }
            metadataSources { artifact() }
            content { includeModule("dev.rowdiet", "rowdiet-wasm-pgexact") }
        }
        mavenCentral()
    }
}
