package dev.rowdiet.internal;

import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.Machine;
import com.dylibso.chicory.wasm.WasmModule;
import dev.rowdiet.spi.RowdietBackend;
import dev.rowdiet.wasm.RowdietModule;
import java.util.function.Function;

/** The embedded default backend (pure-Rust sqlparser build of the rowdiet module). */
public final class SqlparserBackend implements RowdietBackend {
    @Override
    public String parserName() {
        return "sqlparser";
    }

    @Override
    public WasmModule wasmModule() {
        return RowdietModule.load();
    }

    @Override
    public Function<Instance, Machine> machineFactory() {
        return RowdietModule::create;
    }
}
