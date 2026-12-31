rootProject.name = "rowdiet-jvm-build"

include("rowdiet-jvm", "rowdiet-maven-plugin", "gradle-plugin")
project(":rowdiet-jvm").projectDir = file("core")
project(":rowdiet-maven-plugin").projectDir = file("maven-plugin")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
