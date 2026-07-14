rootProject.name = "rowdiet-jvm"

include("core", "gradle-plugin", "pgexact")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
