plugins {
    java
    `maven-publish`
}

group = "dev.rowdiet"
version = "0.1.0"

base {
    archivesName = "rowdiet-maven-plugin"
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
}

dependencies {
    implementation(project(":core"))
    compileOnly(libs.maven.plugin.api)
}

// The plugin descriptor is hand-written (src/main/resources/META-INF/maven/plugin.xml): two
// mojos with flat parameters do not justify a descriptor-generator plugin. The real-mvn
// functional tests below are what validate it.
publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "rowdiet-maven-plugin"
            from(components["java"])
            pom.packaging = "maven-plugin"
        }
    }
    repositories {
        maven {
            name = "functionalTest"
            url = uri(rootProject.layout.buildDirectory.dir("functional-maven-repo"))
        }
    }
}

val functionalTest: SourceSet = sourceSets.create("functionalTest")

dependencies {
    "functionalTestImplementation"(platform(libs.junit.bom))
    "functionalTestImplementation"(libs.junit.jupiter)
    "functionalTestRuntimeOnly"(libs.junit.platform.launcher)
}

val functionalRepo = rootProject.layout.buildDirectory.dir("functional-maven-repo")

val functionalTestTask = tasks.register<Test>("functionalTest") {
    description = "Runs the plugin against real mvn invocations resolving from a file repo."
    group = "verification"
    dependsOn(
        "publishMavenPublicationToFunctionalTestRepository",
        ":core:publishMavenPublicationToFunctionalTestRepository",
        ":pgexact:publishMavenPublicationToFunctionalTestRepository",
    )
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    useJUnitPlatform()
    systemProperty("rowdiet.version", version.toString())
    doFirst {
        systemProperty("rowdiet.functionalRepo", functionalRepo.get().asFile.absolutePath)
    }
    // Same CI-hygiene scrub as the Gradle plugin's functional tests: fixture builds must not
    // annotate rowdiet-jvm's own CI run or append to its job summary.
    environment("GITHUB_ACTIONS", "false")
    environment.remove("GITHUB_STEP_SUMMARY")
}

tasks.check {
    dependsOn(functionalTestTask)
}
