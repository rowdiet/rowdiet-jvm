// `stageForCentral` writes the library and the Maven plugin to build/staging-deploy, in the layout of a repository. Zip
// it and upload it to the Central Portal, as release.yml does. The Gradle plugin goes to the Plugin Portal, with
// `:gradle-plugin:publishPlugins`.
val staging = layout.buildDirectory.dir("staging-deploy")

val cleanStaging by tasks.registering(Delete::class) {
    delete(staging)
}

val stageForCentral by tasks.registering {
    group = "publishing"
    description = "Stages the library and the Maven plugin under build/staging-deploy for the upload to Central."
    dependsOn(cleanStaging)
}

subprojects {
    tasks.withType<JavaCompile>().configureEach {
        options.release = 11
        options.encoding = "UTF-8"
    }
    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
    }
    tasks.withType<Test>().configureEach {
        // The builds under test must not annotate the pull request that tests them.
        environment("GITHUB_ACTIONS", "false")
    }
    plugins.withType<JavaPlugin> {
        configure<TestingExtension> {
            suites.withType<JvmTestSuite>().configureEach { useJUnitJupiter(rootProject.libs.versions.junit) }
        }
    }
    plugins.withType<MavenPublishPlugin> {
        configure<PublishingExtension> {
            publications.withType<MavenPublication>().configureEach {
                pom {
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
    }
}

configure(listOf(project(":rowdiet-jvm"), project(":rowdiet-maven-plugin"))) {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    apply(plugin = "signing")
    configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }
    configure<PublishingExtension> {
        publications.create<MavenPublication>("maven") {
            from(components["java"])
            pom {
                name = project.name
                description = provider { project.description }
            }
        }
        repositories.maven(staging) { name = "staging" }
    }
    // Central takes only signed files. Without a key the files are for a look and for the tests.
    val signingKey = providers.environmentVariable("SIGNING_KEY")
    if (signingKey.isPresent) {
        configure<SigningExtension> {
            useInMemoryPgpKeys(signingKey.get(), "")
            sign(the<PublishingExtension>().publications)
        }
    }
    val publish = tasks.withType<PublishToMavenRepository>()
    publish.configureEach { mustRunAfter(cleanStaging) }
    stageForCentral { dependsOn(publish) }
}
