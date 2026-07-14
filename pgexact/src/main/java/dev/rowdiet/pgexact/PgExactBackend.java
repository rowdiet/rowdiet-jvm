package dev.rowdiet.pgexact;

import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.Machine;
import com.dylibso.chicory.wasm.WasmModule;
import dev.rowdiet.pgexact.wasm.PgExactModule;
import dev.rowdiet.spi.RowdietBackend;
import java.util.function.Function;

/**
 * The pg-exact backend: the real PostgreSQL grammar (libpg_query) compiled into the rowdiet wasm
 * module. Statement parsing runs ~an order of magnitude slower than sqlparser because the two
 * bison parser functions exceed the JVM method-size limit and execute interpreted; everything
 * else is precompiled. Select it via {@code RowdietConfig.builder().parser("pg-exact")}.
 */
public final class PgExactBackend implements RowdietBackend {
    @Override
    public String parserName() {
        return "pg-exact";
    }

    @Override
    public WasmModule wasmModule() {
        return PgExactModule.load();
    }

    @Override
    public Function<Instance, Machine> machineFactory() {
        return PgExactModule::create;
    }
}
