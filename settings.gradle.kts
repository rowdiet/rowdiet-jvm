rootProject.name = "rowdiet-jvm"

include("core", "gradle-plugin", "pgexact", "maven-plugin")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
