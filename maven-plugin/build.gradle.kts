import org.apache.tools.ant.filters.ReplaceTokens

description = "Finds the columns that a Postgres migration puts in a wasteful order, and says which ones to move."

dependencies {
    implementation(project(":rowdiet-jvm"))
    compileOnly(libs.maven.plugin.api)
}

// The descriptor is written by hand, because one goal does not justify a plugin that generates it. Maven refuses a
// plugin whose descriptor has another version than the artifact, so it gets the version here.
tasks.processResources {
    val descriptorVersion = version.toString()
    inputs.property("descriptorVersion", descriptorVersion)
    filesMatching("META-INF/maven/plugin.xml") {
        filter<ReplaceTokens>("tokens" to mapOf("rowdietVersion" to descriptorVersion))
    }
}

publishing.publications.named<MavenPublication>("maven") {
    pom.packaging = "maven-plugin"
}

// The tests run mvn, which finds the plugin in the staged repository.
tasks.test {
    dependsOn(":stageForCentral")
    systemProperty("rowdiet.version", version.toString())
    systemProperty("rowdiet.repository", rootProject.layout.buildDirectory.dir("staging-deploy").get().asFile.path)
}
