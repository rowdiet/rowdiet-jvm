package dev.rowdiet.internal;

import com.dylibso.chicory.runtime.ImportValues;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.wasi.WasiOptions;
import com.dylibso.chicory.wasi.WasiPreview1;
import com.dylibso.chicory.wasm.ChicoryException;
import com.dylibso.chicory.wasm.WasmModule;
import com.dylibso.chicory.wasm.types.ExportSection;
import dev.rowdiet.RowdietException;
import dev.rowdiet.spi.RowdietBackend;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The wasm ABI host: one fresh instance per call (~2 ms; the WasmModule is a cached singleton
 * with a ~150 ms one-time class-load warmup), which keeps calls isolated and thread-safe. Modules
 * are wasip1 reactors precompiled to JVM classes at build time — the backend supplies the machine
 * factory, so no interpreter path and no runtime compiler.
 */
public final class WasmLint {
    private WasmLint() {
    }

    public static String lint(String inputJson, RowdietBackend backend) {
        byte[] input = inputJson.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream moduleOutput = new ByteArrayOutputStream();
        WasiOptions options = WasiOptions.builder().withStdout(moduleOutput).withStderr(moduleOutput).build();
        try (WasiPreview1 wasi = WasiPreview1.builder().withOptions(options).build()) {
            Instance instance = Instance.builder(backend.wasmModule())
                    .withImportValues(ImportValues.builder().addFunction(wasi.toHostFunctions()).build())
                    .withMachineFactory(backend.machineFactory())
                    .withStart(false)
                    .build();
            callInitializeIfExported(instance, backend.wasmModule());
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
