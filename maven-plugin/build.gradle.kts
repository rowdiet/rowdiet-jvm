import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    java
    `maven-publish`
    signing
}

group = "dev.rowdiet"
version = "0.1.3"

base {
    archivesName = "rowdiet-maven-plugin"
}

// maven rejects a plugin whose descriptor version differs from the artifact version, so the
// hand-written descriptor carries a token instead of a literal that a release would have to remember
tasks.processResources {
    val descriptorVersion = version.toString()
    inputs.property("descriptorVersion", descriptorVersion)
    filesMatching("META-INF/maven/plugin.xml") {
        filter<ReplaceTokens>("tokens" to mapOf("rowdietVersion" to descriptorVersion))
    }
}

java {
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
}

dependencies {
    implementation(project(":core"))
    compileOnly(libs.maven.plugin.api)
}

// The plugin descriptor is hand-written (src/main/resources/META-INF/maven/plugin.xml): one
// mojo with flat parameters does not justify a descriptor-generator plugin. The real-mvn
// functional tests below are what validate it.
publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "rowdiet-maven-plugin"
            from(components["java"])
            pom.packaging = "maven-plugin"
            pom {
                name = "rowdiet-maven-plugin"
                description = "Finds the columns that a Postgres migration puts in a wasteful order, and says which ones to move."
                url = "https://github.com/rowdiet/rowdiet-jvm"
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
                developers {
                    developer {
                        id = "rowdiet"
                        name = "rowdiet"
                        url = "https://github.com/rowdiet"
                    }
                }
                scm {
                    url = "https://github.com/rowdiet/rowdiet-jvm"
                    connection = "scm:git:https://github.com/rowdiet/rowdiet-jvm.git"
                    developerConnection = "scm:git:ssh://git@github.com/rowdiet/rowdiet-jvm.git"
                }
            }
        }
    }
    repositories {
        maven {
            name = "functionalTest"
            url = uri(rootProject.layout.buildDirectory.dir("functional-maven-repo"))
        }
        maven {
            name = "localStaging"
            url = uri(rootProject.layout.buildDirectory.dir("staging-deploy"))
        }
    }
}

val signingKey = providers.environmentVariable("SIGNING_KEY")
signing {
    setRequired { signingKey.isPresent }
    if (signingKey.isPresent) {
        useInMemoryPgpKeys(signingKey.get(), providers.environmentVariable("SIGNING_PASSWORD").orNull ?: "")
    }
    sign(publishing.publications["maven"])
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
    )
    testClassesDirs = functionalTest.output.classesDirs
    // The tests see the plugin only through the repository, so this makes them run again when it changes.
    classpath = functionalTest.runtimeClasspath + sourceSets.main.get().runtimeClasspath
    useJUnitPlatform()
    systemProperty("rowdiet.version", version.toString())
    doFirst {
        systemProperty("rowdiet.functionalRepo", functionalRepo.get().asFile.absolutePath)
    }
    // Same CI-hygiene scrub as the Gradle plugin's functional tests: fixture builds must not
    // annotate rowdiet-jvm's own CI run.
    environment("GITHUB_ACTIONS", "false")
}

tasks.check {
    dependsOn(functionalTestTask)
}
