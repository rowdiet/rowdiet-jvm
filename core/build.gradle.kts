plugins {
    `java-library`
    `maven-publish`
    signing
}

group = "dev.rowdiet"
version = "0.1.1"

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

val chicoryCompilerCli: Configuration by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    implementation(libs.chicory.runtime)
    implementation(libs.chicory.wasi)
    implementation(libs.chicory.wasm)
    implementation(libs.chicory.log)
    chicoryCompilerCli(libs.chicory.compiler.cli)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The wasm module is staged by scripts/fetch-wasm.sh and precompiled to JVM classes here, so the
// jar ships classes + .meta and the runtime needs no Chicory compiler (and no ASM).
val wasmFile = layout.projectDirectory.file("wasm/rowdiet_wasm.wasm")
val chicoryClassesDir = layout.buildDirectory.dir("chicory/classes")
val chicorySourcesDir = layout.buildDirectory.dir("chicory/sources")
val chicoryMetaDir = layout.buildDirectory.dir("chicory/meta")

val verifyWasmStaged by tasks.registering {
    val wasm = wasmFile.asFile
    doLast {
        check(wasm.exists()) {
            "missing ${wasm.path} — run scripts/fetch-wasm.sh (set ROWDIET_REPO if the rowdiet checkout is not ~/projs/rowdiet)"
        }
    }
}

val compileWasm by tasks.registering(JavaExec::class) {
    description = "Precompiles the rowdiet wasm module to JVM classes (Chicory build-time compiler)."
    group = "build"
    dependsOn(verifyWasmStaged)
    classpath = chicoryCompilerCli
    mainClass = "com.dylibso.chicory.experimental.compiler.cli.Cli"
    inputs.file(wasmFile).withPropertyName("wasmModule").withPathSensitivity(PathSensitivity.NONE)
    outputs.dir(chicoryClassesDir).withPropertyName("classesDir")
    outputs.dir(chicorySourcesDir).withPropertyName("sourcesDir")
    outputs.dir(chicoryMetaDir).withPropertyName("metaDir")
    outputs.cacheIf { true }
    argumentProviders.add {
        listOf(
            "--class-dir=${chicoryClassesDir.get().asFile.path}",
            "--source-dir=${chicorySourcesDir.get().asFile.path}",
            "--wasm-dir=${chicoryMetaDir.get().asFile.path}",
            "--prefix=dev.rowdiet.wasm.RowdietModule",
            "--interpreter-fallback=FAIL",
            wasmFile.asFile.path,
        )
    }
    doFirst {
        listOf(chicoryClassesDir, chicorySourcesDir, chicoryMetaDir).forEach { it.get().asFile.deleteRecursively() }
    }
}

sourceSets.main {
    java.srcDir(files(chicorySourcesDir).builtBy(compileWasm))
    resources.srcDir(files(chicoryMetaDir).builtBy(compileWasm))
    resources.srcDir(files(chicoryClassesDir).builtBy(compileWasm))
}

tasks.compileJava {
    classpath += files(chicoryClassesDir).builtBy(compileWasm)
}

tasks.test {
    useJUnitPlatform()
}
