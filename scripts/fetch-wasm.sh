#!/bin/sh
# Build the sqlparser-only wasm module in the rowdiet Rust repo and stage it for the core build.
# Point ROWDIET_REPO elsewhere if your checkout differs; once rowdiet publishes release
# artifacts, this becomes a download instead. The staged .wasm stays out of git.
set -eu
ROWDIET_REPO="${ROWDIET_REPO:-$HOME/projs/rowdiet}"
HERE="$(cd "$(dirname "$0")" && pwd)"
(cd "$ROWDIET_REPO" && cargo build --profile wasm --target wasm32-wasip1 -p rowdiet-wasm --no-default-features)
mkdir -p "$HERE/../core/wasm"
cp "$ROWDIET_REPO/target/wasm32-wasip1/wasm/rowdiet_wasm.wasm" "$HERE/../core/wasm/rowdiet_wasm.wasm"
ls -l "$HERE/../core/wasm/rowdiet_wasm.wasm"
