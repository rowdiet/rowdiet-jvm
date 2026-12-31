plugins {
    `java-library`
    `maven-publish`
    signing
}

group = "dev.rowdiet"
version = "0.1.3"

base {
    archivesName = "rowdiet-jvm"
}

java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "rowdiet-jvm"
            from(components["java"])
            pom {
                name = "rowdiet-jvm"
                description = "In-process rowdiet: the Postgres column-tetris migration linter as a JVM library."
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

// Signs only when a key is provided (SIGNING_KEY/SIGNING_PASSWORD env, ASCII-armored) so local
// builds and the functional-test publish work unsigned; Maven Central requires the signature.
val signingKey = providers.environmentVariable("SIGNING_KEY")
signing {
    setRequired { signingKey.isPresent }
    if (signingKey.isPresent) {
        useInMemoryPgpKeys(signingKey.get(), providers.environmentVariable("SIGNING_PASSWORD").orNull ?: "")
    }
    sign(publishing.publications["maven"])
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
}

val endiveCompilerCli: Configuration by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    implementation(libs.endive.runtime)
    implementation(libs.endive.wasi)
    implementation(libs.endive.wasm)
    endiveCompilerCli(libs.endive.compiler.cli)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The wasm module is staged by scripts/fetch-wasm.sh and compiled to JVM classes here, so the jar ships
// classes + .meta and the runtime needs no compiler (and no ASM). PostgreSQL's parser functions are larger
// than a JVM method can be, so the compiler splits them. One of them jumps through a table of 10,000 bytes,
// more than the 8,000 that a part may have by default. If a later module does not compile, raise the limit:
// it makes fewer parts, but slower ones.
val wasmFile = layout.projectDirectory.file("wasm/rowdiet_wasm.wasm")
val endiveClassesDir = layout.buildDirectory.dir("endive/classes")
val endiveSourcesDir = layout.buildDirectory.dir("endive/sources")
val endiveMetaDir = layout.buildDirectory.dir("endive/meta")

val verifyWasmStaged by tasks.registering {
    val wasm = wasmFile.asFile
    doLast {
        check(wasm.exists()) {
            "missing ${wasm.path}, run scripts/fetch-wasm.sh (see its header)"
        }
    }
}

val compileWasm by tasks.registering(JavaExec::class) {
    description = "Precompiles the rowdiet wasm module to JVM classes (Endive build-time compiler)."
    group = "build"
    dependsOn(verifyWasmStaged)
    classpath = endiveCompilerCli
    jvmArgs("-Dendive.hugeMethodLimit=12000")
    mainClass = "run.endive.experimental.compiler.cli.Cli"
    inputs.file(wasmFile).withPropertyName("wasmModule").withPathSensitivity(PathSensitivity.NONE)
    outputs.dir(endiveClassesDir).withPropertyName("classesDir")
    outputs.dir(endiveSourcesDir).withPropertyName("sourcesDir")
    outputs.dir(endiveMetaDir).withPropertyName("metaDir")
    outputs.cacheIf { true }
    argumentProviders.add {
        listOf(
            "--class-dir=${endiveClassesDir.get().asFile.path}",
            "--source-dir=${endiveSourcesDir.get().asFile.path}",
            "--wasm-dir=${endiveMetaDir.get().asFile.path}",
            "--prefix=dev.rowdiet.wasm.RowdietModule",
            "--interpreter-fallback=FAIL",
            "--method-splitting",
            wasmFile.asFile.path,
        )
    }
    doFirst {
        listOf(endiveClassesDir, endiveSourcesDir, endiveMetaDir).forEach { it.get().asFile.deleteRecursively() }
    }
}

sourceSets.main {
    java.srcDir(files(endiveSourcesDir).builtBy(compileWasm))
    resources.srcDir(files(endiveMetaDir).builtBy(compileWasm))
    resources.srcDir(files(endiveClassesDir).builtBy(compileWasm))
}

tasks.compileJava {
    classpath += files(endiveClassesDir).builtBy(compileWasm)
}

tasks.named<Jar>("sourcesJar") {
    exclude("**/*.class", "**/*.meta")
}

tasks.test {
    useJUnitPlatform()
}
