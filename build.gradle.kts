// Stages the three Maven Central modules (core, pgexact, maven-plugin) into one directory,
// build/staging-deploy, in standard repository layout. With SIGNING_KEY / SIGNING_PASSWORD set
// (an ASCII-armored PGP secret key + its passphrase) the artifacts are signed as Central requires;
// without them the stage still runs for local inspection. Zip build/staging-deploy and upload it
// to the Central Portal (central.sonatype.com "Publish Component", or its Publisher API) — the
// upload is a credentialed step the maintainer runs. The gradle-plugin publishes separately to the
// Gradle Plugin Portal via `:gradle-plugin:publishPlugins`.
tasks.register("stageForCentral") {
    group = "publishing"
    description = "Stages core, pgexact and maven-plugin artifacts under build/staging-deploy for Central upload."
    dependsOn(
        ":core:publishMavenPublicationToLocalStagingRepository",
        ":pgexact:publishMavenPublicationToLocalStagingRepository",
        ":maven-plugin:publishMavenPublicationToLocalStagingRepository",
    )
}
