// Stages the three Maven Central modules (core, pgexact, maven-plugin) into one directory,
// build/staging-deploy, in standard repository layout. With SIGNING_KEY / SIGNING_PASSWORD set
// (an ASCII-armored PGP secret key + its passphrase) the artifacts are signed as Central requires;
// without them the stage still runs for local inspection. Zip build/staging-deploy and upload it
// to the Central Portal (central.sonatype.com "Publish Component", or its Publisher API) — the
// upload is a credentialed step the maintainer runs. The gradle-plugin publishes separately to the
// Gradle Plugin Portal via `:gradle-plugin:publishPlugins`.
//
// cleanStaging wipes build/staging-deploy before stageForCentral publishes into it: the localStaging
// publish does not prune, so a prior run's signatures/checksums would otherwise linger next to
// freshly-built jars they no longer match — a mixed bundle Central rejects. Only stageForCentral
// pulls it in (a lone `:module:publish...` is left alone so it can't wipe a sibling's output).
val cleanStaging by tasks.registering(Delete::class) {
    delete(layout.buildDirectory.dir("staging-deploy"))
}

val stagingPublishTasks = listOf(
    ":core:publishMavenPublicationToLocalStagingRepository",
    ":pgexact:publishMavenPublicationToLocalStagingRepository",
    ":maven-plugin:publishMavenPublicationToLocalStagingRepository",
)

listOf("core", "pgexact", "maven-plugin").forEach { name ->
    project(":$name").afterEvaluate {
        tasks.named("publishMavenPublicationToLocalStagingRepository").configure {
            mustRunAfter(cleanStaging)
        }
    }
}

tasks.register("stageForCentral") {
    group = "publishing"
    description = "Stages core, pgexact and maven-plugin artifacts under build/staging-deploy for Central upload."
    dependsOn(cleanStaging)
    dependsOn(stagingPublishTasks)
}
