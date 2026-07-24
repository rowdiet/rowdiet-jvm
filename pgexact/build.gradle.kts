plugins {
    `java-library`
    `maven-publish`
}

group = "dev.rowdiet"
version = "0.1.0"

base {
    archivesName = "rowdiet-jvm-pgexact"
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "rowdiet-jvm-pgexact"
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
    api(project(":core"))
    implementation(libs.chicory.runtime)
    implementation(libs.chicory.wasm)
    chicoryCompilerCli(libs.chicory.compiler.cli)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Same wiring shape as core's compileWasm, with one pg-exact difference: PostgreSQL's two bison
// parser functions exceed the JVM's 64 KB method limit and cannot be compiled — they run in
// Chicory's interpreter (part of the runtime jar; still no ASM). WARN plus the exact-count check
// below keeps that explicit: a wasm bump changing the fallback count must be a conscious
// decision, not silent parse-speed drift.
val expectedInterpreterFallbacks = 2
val wasmFile = layout.projectDirectory.file("wasm/rowdiet-pgexact.wasm")
val chicoryClassesDir = layout.buildDirectory.dir("chicory/classes")
val chicorySourcesDir = layout.buildDirectory.dir("chicory/sources")
val chicoryMetaDir = layout.buildDirectory.dir("chicory/meta")
val compileWasmLog = layout.buildDirectory.file("chicory/compile-wasm.log")

val verifyWasmStaged by tasks.registering {
    val wasm = wasmFile.asFile
    doLast {
        check(wasm.exists()) {
            "missing ${wasm.path} — run scripts/fetch-wasm-pgexact.sh (needs a wasi-sdk; see the script header)"
        }
    }
}

val compileWasm by tasks.registering(JavaExec::class) {
    description = "Precompiles the pg-exact rowdiet wasm module to JVM classes (Chicory build-time compiler)."
    group = "build"
    dependsOn(verifyWasmStaged)
    classpath = chicoryCompilerCli
    mainClass = "com.dylibso.chicory.experimental.compiler.cli.Cli"
    inputs.file(wasmFile).withPropertyName("wasmModule").withPathSensitivity(PathSensitivity.NONE)
    inputs.property("expectedInterpreterFallbacks", expectedInterpreterFallbacks)
    outputs.dir(chicoryClassesDir).withPropertyName("classesDir")
    outputs.dir(chicorySourcesDir).withPropertyName("sourcesDir")
    outputs.dir(chicoryMetaDir).withPropertyName("metaDir")
    outputs.file(compileWasmLog).withPropertyName("compileLog")
    outputs.cacheIf { true }
    argumentProviders.add {
        listOf(
            "--class-dir=${chicoryClassesDir.get().asFile.path}",
            "--source-dir=${chicorySourcesDir.get().asFile.path}",
            "--wasm-dir=${chicoryMetaDir.get().asFile.path}",
            "--prefix=dev.rowdiet.pgexact.wasm.PgExactModule",
            "--interpreter-fallback=WARN",
            wasmFile.asFile.path,
        )
    }
    doFirst {
        listOf(chicoryClassesDir, chicorySourcesDir, chicoryMetaDir).forEach { it.get().asFile.deleteRecursively() }
        val log = compileWasmLog.get().asFile
        log.parentFile.mkdirs()
        val stream = log.outputStream()
        standardOutput = stream
        errorOutput = stream
    }
    doLast {
        val warnings = compileWasmLog.get().asFile.readLines().filter { it.contains("interpreted mode") }
        check(warnings.size == expectedInterpreterFallbacks) {
            "pg-exact precompile produced ${warnings.size} interpreter fallback(s), " +
                "expected $expectedInterpreterFallbacks:\n" + warnings.joinToString("\n")
        }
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
