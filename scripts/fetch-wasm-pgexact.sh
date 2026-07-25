#!/bin/sh
# Stage the pg-exact wasm module for the pgexact build. Two modes:
#   ROWDIET_RELEASE_TAG set  -> download the official wasm from the rowdiet GitHub release and
#                               verify it against SHA256SUMS (byte-exact, no toolchain needed).
#   ROWDIET_RELEASE_TAG unset -> build from source in ROWDIET_REPO (needs a wasi-sdk C toolchain;
#                               build-wasip1.sh honors WASI_SDK, default /opt/wasi-sdk-33.0).
# ROWDIET_RELEASE_REPO overrides the release repo (default rowdiet/rowdiet). The staged .wasm
# stays out of git.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="$HERE/../pgexact/wasm/rowdiet-pgexact.wasm"
mkdir -p "$(dirname "$DEST")"

verify_sha256() {
    # stdin: the SHA256SUMS line(s) for the file in the current directory.
    if command -v sha256sum >/dev/null 2>&1; then sha256sum -c -; else shasum -a 256 -c -; fi
}

if [ -n "${ROWDIET_RELEASE_TAG:-}" ]; then
    repo="${ROWDIET_RELEASE_REPO:-rowdiet/rowdiet}"
    tmp="$(mktemp -d)"
    gh release download "$ROWDIET_RELEASE_TAG" --repo "$repo" \
        --pattern '*pgexact*wasip1.wasm' --pattern 'SHA256SUMS' --dir "$tmp" --clobber
    asset="$(ls "$tmp"/*pgexact*wasip1.wasm)"
    ( cd "$tmp" && grep "$(basename "$asset")" SHA256SUMS | verify_sha256 )
    cp "$asset" "$DEST"
    rm -rf "$tmp"
    echo "downloaded + verified $(basename "$asset") from $repo@$ROWDIET_RELEASE_TAG"
    ls -l "$DEST"
    exit 0
fi

ROWDIET_REPO="${ROWDIET_REPO:-$HOME/projs/rowdiet}"
"$ROWDIET_REPO/wasm/build-wasip1.sh"
cp "$ROWDIET_REPO/target/wasm32-wasip1/wasm/rowdiet_wasm.wasm" "$DEST"
ls -l "$DEST"
