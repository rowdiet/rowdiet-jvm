rootProject.name = "rowdiet-jvm"

include("core", "gradle-plugin", "maven-plugin")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
