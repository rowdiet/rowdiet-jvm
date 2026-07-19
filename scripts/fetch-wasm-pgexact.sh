#!/bin/sh
# Build the pg-exact wasm module (libpg_query linked in — needs a wasi-sdk C toolchain) in the
# rowdiet Rust repo and stage it for the pgexact build. build-wasip1.sh honors WASI_SDK (default
# /opt/wasi-sdk-33.0); ROWDIET_REPO as in fetch-wasm.sh. Note: the Rust build writes both module
# variants to the same target path, so this stages immediately after building.
set -eu
ROWDIET_REPO="${ROWDIET_REPO:-$HOME/projs/rowdiet}"
HERE="$(cd "$(dirname "$0")" && pwd)"
"$ROWDIET_REPO/wasm/build-wasip1.sh"
mkdir -p "$HERE/../pgexact/wasm"
cp "$ROWDIET_REPO/target/wasm32-wasip1/wasm/rowdiet_wasm.wasm" "$HERE/../pgexact/wasm/rowdiet-pgexact.wasm"
ls -l "$HERE/../pgexact/wasm/rowdiet-pgexact.wasm"
