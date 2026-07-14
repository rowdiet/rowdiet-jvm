package dev.rowdiet.spi;

import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.Machine;
import com.dylibso.chicory.wasm.WasmModule;
import java.util.function.Function;

/**
 * A parser backend: one rowdiet wasm module precompiled to JVM classes, discovered via
 * {@link java.util.ServiceLoader}. The core jar ships {@code sqlparser}; the
 * {@code dev.rowdiet:rowdiet-jvm-pgexact} add-on ships {@code pg-exact}.
 */
public interface RowdietBackend {
    /** Backend name as selected by config and reported in the output envelope's {@code parser} field. */
    String parserName();

    WasmModule wasmModule();

    Function<Instance, Machine> machineFactory();
}
