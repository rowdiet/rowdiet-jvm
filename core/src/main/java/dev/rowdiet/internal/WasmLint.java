package dev.rowdiet.internal;

import com.dylibso.chicory.runtime.ImportValues;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.wasi.WasiOptions;
import com.dylibso.chicory.wasi.WasiPreview1;
import com.dylibso.chicory.wasm.ChicoryException;
import com.dylibso.chicory.wasm.WasmModule;
import com.dylibso.chicory.wasm.types.ExportSection;
import dev.rowdiet.RowdietException;
import dev.rowdiet.wasm.RowdietModule;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/**
 * The wasm ABI host: one fresh instance per call (~2 ms; the WasmModule is a cached singleton
 * with a ~150 ms one-time class-load warmup), which keeps calls isolated and thread-safe. The module
 * is a wasip1 reactor, precompiled to JVM classes at build time.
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
            Thread.currentThread().interrupt();
            throw new RowdietException("rowdiet was interrupted", e);
        }
    }

    private static String run(String inputJson) {
        byte[] input = inputJson.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream moduleOutput = new ByteArrayOutputStream();
        WasiOptions options = WasiOptions.builder().withStdout(moduleOutput).withStderr(moduleOutput).build();
        try (WasiPreview1 wasi = WasiPreview1.builder().withOptions(options).build()) {
            WasmModule module = RowdietModule.load();
            Instance instance = Instance.builder(module)
                    .withImportValues(ImportValues.builder().addFunction(wasi.toHostFunctions()).build())
                    .withMachineFactory(RowdietModule::create)
                    .withStart(false)
                    .build();
            callInitializeIfExported(instance, module);
            long inPtr = instance.export("rowdiet_alloc").apply(input.length)[0];
            instance.memory().write((int) inPtr, input);
            long packed = instance.export("rowdiet_lint").apply(inPtr, input.length)[0];
            int outPtr = (int) (packed >>> 32);
            int outLen = (int) packed;
            byte[] output = instance.memory().readBytes(outPtr, outLen);
            instance.export("rowdiet_free").apply(inPtr, input.length);
            instance.export("rowdiet_free").apply(outPtr, outLen);
            return new String(output, StandardCharsets.UTF_8);
        } catch (ChicoryException e) {
            throw new RowdietException(trapMessage(e, moduleOutput), e);
        }
    }

    private static void callInitializeIfExported(Instance instance, WasmModule module) {
        ExportSection exports = module.exportSection();
        for (int i = 0; i < exports.exportCount(); i++) {
            if ("_initialize".equals(exports.getExport(i).name())) {
                instance.export("_initialize").apply();
                return;
            }
        }
    }

    private static String trapMessage(ChicoryException e, ByteArrayOutputStream moduleOutput) {
        StringBuilder message = new StringBuilder("rowdiet wasm module failed: ").append(e.getMessage());
        if (moduleOutput.size() > 0) {
            message.append("\nmodule output:\n").append(new String(moduleOutput.toByteArray(), StandardCharsets.UTF_8));
        }
        return message.toString();
    }
}
