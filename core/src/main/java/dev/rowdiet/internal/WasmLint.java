package dev.rowdiet.internal;

import dev.rowdiet.RowdietException;
import dev.rowdiet.wasm.RowdietModule;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import run.endive.runtime.ImportValues;
import run.endive.runtime.Instance;
import run.endive.wasi.WasiOptions;
import run.endive.wasi.WasiPreview1;
import run.endive.wasm.WasmEngineException;

/**
 * The host of the wasm module, which is a wasip1 reactor, compiled to JVM classes at build time. Each call gets a fresh
 * instance, which keeps the calls isolated and thread-safe. The first call loads the classes in about 150 ms, and
 * later ones need less than 1 ms for the instance.
 */
public final class WasmLint {
    /** The parser calls itself for each nested part of a statement, and the thread of a caller may have only 1 MB. */
    private static final long STACK_BYTES = 64L << 20;

    private WasmLint() {
    }

    public static String lint(String inputJson) {
        FutureTask<String> call = new FutureTask<>(() -> run(inputJson));
        new Thread(null, call, "rowdiet", STACK_BYTES).start();
        try {
            return call.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RowdietException
                    ? (RowdietException) e.getCause()
                    : new RowdietException("rowdiet failed: " + e.getCause(), e.getCause());
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new RowdietException("rowdiet was interrupted", e);
        }
    }

    private static String run(String inputJson) {
        byte[] input = inputJson.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream moduleOutput = new ByteArrayOutputStream();
        WasiOptions options = WasiOptions.builder().withStdout(moduleOutput).withStderr(moduleOutput).build();
        try (WasiPreview1 wasi = WasiPreview1.builder().withOptions(options).build()) {
            Instance instance = Instance.builder(RowdietModule.load())
                    .withImportValues(ImportValues.builder().addFunction(wasi.toHostFunctions()).build())
                    .withMachineFactory(RowdietModule::create)
                    .withStart(false)
                    .build();
            instance.export("_initialize").apply();
            long inPtr = instance.export("rowdiet_alloc").apply(input.length)[0];
            instance.memory().write((int) inPtr, input);
            long packed = instance.export("rowdiet_lint").apply(inPtr, input.length)[0];
            int outPtr = (int) (packed >>> 32);
            int outLen = (int) packed;
            return new String(instance.memory().readBytes(outPtr, outLen), StandardCharsets.UTF_8);
        } catch (WasmEngineException e) {
            String printed = moduleOutput.toString(StandardCharsets.UTF_8);
            throw new RowdietException("rowdiet wasm module failed: " + e.getMessage() + "\n" + printed, e);
        }
    }
}
