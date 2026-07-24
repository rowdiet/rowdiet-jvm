plugins {
    `java-library`
    `maven-publish`
}

group = "dev.rowdiet"
version = "0.1.0"

base {
    archivesName = "rowdiet-jvm"
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "rowdiet-jvm"
            from(components["java"])
        }
    }
    repositories {
        maven {
            name = "functionalTest"
            url = uri(rootProject.layout.buildDirectory.dir("functional-maven-repo"))
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
    options.encoding = "UTF-8"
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
