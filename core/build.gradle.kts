description = "In-process rowdiet: the Postgres column-tetris migration linter as a JVM library."

val rowdietModule: Configuration by configurations.creating {
    isCanBeConsumed = false
}

val endiveCompiler: Configuration by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    implementation(libs.endive.runtime)
    implementation(libs.endive.wasi)
    implementation(libs.endive.wasm)
    endiveCompiler(libs.endive.compiler.cli)
    // -Prowdiet.module=FILE takes a module that is not released yet.
    val file = providers.gradleProperty("rowdiet.module").map { files(rootProject.file(it)) }
    rowdietModule(file.orNull ?: "dev.rowdiet:rowdiet-wasm-pgexact:${libs.versions.rowdiet.get()}@wasm")
}

val endiveClassesDir = layout.buildDirectory.dir("endive/classes")
val endiveSourcesDir = layout.buildDirectory.dir("endive/sources")
val endiveMetaDir = layout.buildDirectory.dir("endive/meta")

// Compiles the wasm module of the rowdiet release, so the jar ships classes and the runtime needs no compiler. The
// parser functions of PostgreSQL are larger than a JVM method can be, and Endive splits them. One of them jumps
// through a table of 10,000 bytes, more than the 8,000 that a part may have by default. If a later module does not
// compile, raise the limit: it makes fewer parts, but slower ones.
val compileWasm by tasks.registering(JavaExec::class) {
    description = "Compiles the rowdiet wasm module to JVM classes (Endive build-time compiler)."
    group = "build"
    classpath = endiveCompiler
    mainClass = "run.endive.experimental.compiler.cli.Cli"
    jvmArgs("-Dendive.hugeMethodLimit=12000")
    val module = rowdietModule.elements.map { it.single() }
    inputs.file(module).withPropertyName("wasmModule").withPathSensitivity(PathSensitivity.NONE)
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
            module.get().asFile.path,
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
