#!/usr/bin/env bash
set -euo pipefail

# Keep the literal loader token intact across configure, make and their shells.
exec "${DOWNWIND_NDK_CC:?Missing Android NDK compiler}" \
    -Wl,-z,max-page-size=16384 -Wl,--enable-new-dtags '-Wl,-rpath,${ORIGIN}' "$@"
