#!/bin/sh
# Stage the sqlparser-only wasm module for the core build. Two modes:
#   ROWDIET_RELEASE_TAG set  -> download the official wasm from the rowdiet GitHub release and
#                               verify it against SHA256SUMS (byte-exact, no toolchain needed).
#   ROWDIET_RELEASE_TAG unset -> build from source in ROWDIET_REPO (pure Rust, no C toolchain).
# ROWDIET_RELEASE_REPO overrides the release repo (default rowdiet/rowdiet). Note: the sqlparser
# variant first ships as a release asset from the rowdiet tag AFTER v0.1.0; until then, download
# mode has no sqlparser asset and you must build from source. The staged .wasm stays out of git.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="$HERE/../core/wasm/rowdiet_wasm.wasm"
mkdir -p "$(dirname "$DEST")"

verify_sha256() {
    if command -v sha256sum >/dev/null 2>&1; then sha256sum -c -; else shasum -a 256 -c -; fi
}

if [ -n "${ROWDIET_RELEASE_TAG:-}" ]; then
    repo="${ROWDIET_RELEASE_REPO:-rowdiet/rowdiet}"
    tmp="$(mktemp -d)"
    gh release download "$ROWDIET_RELEASE_TAG" --repo "$repo" \
        --pattern '*sqlparser*wasip1.wasm' --pattern 'SHA256SUMS' --dir "$tmp" --clobber
    asset="$(ls "$tmp"/*sqlparser*wasip1.wasm)"
    ( cd "$tmp" && grep "$(basename "$asset")" SHA256SUMS | verify_sha256 )
    cp "$asset" "$DEST"
    rm -rf "$tmp"
    echo "downloaded + verified $(basename "$asset") from $repo@$ROWDIET_RELEASE_TAG"
    ls -l "$DEST"
    exit 0
fi

ROWDIET_REPO="${ROWDIET_REPO:-$HOME/projs/rowdiet}"
(cd "$ROWDIET_REPO" && cargo build --profile wasm --target wasm32-wasip1 -p rowdiet-wasm --no-default-features)
cp "$ROWDIET_REPO/target/wasm32-wasip1/wasm/rowdiet_wasm.wasm" "$DEST"
ls -l "$DEST"
