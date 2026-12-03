#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C TZ=UTC
umask 022

readonly revision=ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed
readonly tree=9afbb9b183b46f30e0167962b080bddde04b2743
readonly source_url="https://codeload.github.com/quickjs-ng/quickjs/tar.gz/$revision"
readonly source_sha256=3d5a8705df6a2b1b5ba93641711682872570c3722c210f99e4f68979f3f9dadf
readonly signer=968479A1AFF927E37D1A566BB5690EEEBB952194
readonly ndk_archive=android-ndk-r28c-linux.zip
readonly ndk_version=28.2.13676358
readonly ndk_url="https://dl.google.com/android/repository/$ndk_archive"
readonly ndk_bytes=722261334
readonly ndk_sha1=a7b54a5de87fecd125a17d54f73c446199e72a64
readonly ndk_sha256=dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
readonly name=libdownwind_quickjs.so
readonly artifact=quickjs-evaluator-ba8db47-android-arm64-api29.tar.gz

die() { printf 'Error: %s\n' "$*" >&2; exit 1; }
[[ $# -le 1 ]] || die 'Usage: bash tools/native-build/build-quickjs-evaluator.sh [work-directory]'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || die 'Use a Linux x86-64 host.'
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$script_dir/../.." && pwd -P)
work_root=${1:-"$repo_dir/.native-work/quickjs-evaluator-android"}
for tool in awk curl diff find git sha1sum sha256sum stat tar unzip; do
    command -v "$tool" >/dev/null || die "Required host tool missing: $tool"
done
mkdir -p -- "$work_root"
work_root=$(cd -- "$work_root" && pwd -P)
[[ $work_root =~ ^[a-zA-Z0-9_./-]+$ ]] || die 'Use a work directory without spaces or shell metacharacters.'
free_kib=$(df -Pk "$work_root" | awk 'END {print $4}')
[[ $free_kib =~ ^[0-9]+$ ]] && (( free_kib >= 6 * 1024 * 1024 )) || die 'Need 6 GiB free.'

run=$(mktemp -d "$work_root/run.XXXXXXXX")
stage="$run/artifact"
native="$stage/lib/arm64-v8a"
evidence="$stage/evidence"
mkdir -p -- "$native" "$evidence" "$stage/include" "$stage/licenses" "$work_root/artifacts"
printf 'Build work: %s\n' "$run"

fetch() {
    curl --fail --show-error --silent --location --proto '=https' --proto-redir '=https' \
        --retry 3 --connect-timeout 30 --output "$2" "$1"
}
fetch "$source_url" "$run/source.tar.gz"
printf '%s  %s\n' "$source_sha256" "$run/source.tar.gz" | sha256sum --check --strict
fetch "$ndk_url" "$run/$ndk_archive"
[[ $(stat -c %s "$run/$ndk_archive") == "$ndk_bytes" ]] || die 'NDK archive size mismatch.'
printf '%s  %s\n' "$ndk_sha1" "$run/$ndk_archive" | sha1sum --check --strict
printf '%s  %s\n' "$ndk_sha256" "$run/$ndk_archive" | sha256sum --check --strict
tar -xzf "$run/source.tar.gz" -C "$run"
unzip -q "$run/$ndk_archive" -d "$run"

source="$run/quickjs-$revision"
ndk="$run/android-ndk-r28c"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
clang="$bin/aarch64-linux-android29-clang"
grep -Fxq "Pkg.Revision = $ndk_version" "$ndk/source.properties" || die 'Unexpected NDK revision.'
cp -- "$ndk/source.properties" "$evidence/ndk-source.properties"
cp -- "$script_dir/build-quickjs-evaluator.sh" "$script_dir/check-elf.sh" "$script_dir/quickjs-evaluator.map" "$evidence/"
cp -- "$source/quickjs.h" "$stage/include/"
cp -- "$source/LICENSE" "$stage/licenses/LICENSE"
awk '
    /^UNICODE LICENSE V3$/ { notice=1 }
    notice && /^[[:space:]]*\*\// { finished=1; exit }
    notice { print }
    END { if (!finished) exit 1 }
' "$source/libunicode-table.h" > "$stage/licenses/UNICODE-LICENSE.txt"
for file in quickjs.c dtoa.c libregexp.c libunicode.c quickjs.h cutils.h; do
    awk -v file="$file" '
        NR==1 && !/^\/\*/ { exit }
        NR==1 { printf "\n--- %s ---\n", file }
        { print }
        /\*\// { exit }
    ' "$source/$file"
done > "$stage/licenses/SOURCE-NOTICES.txt"

{
    printf 'Source: %s\nCommit: %s\nTree: %s\nSHA-256: %s\n' "$source_url" "$revision" "$tree" "$source_sha256"
    printf 'Preparation verified the GitHub web-flow signature (%s) and matched archive files to the signed tree.\n' "$signer"
    printf 'No separately signed release archive or publisher attestation. Source patches: none.\n'
    printf 'NDK: r28c (%s)\nSource: %s\nBytes: %s\nUpstream SHA-1: %s\nSHA-256: %s\n' \
        "$ndk_version" "$ndk_url" "$ndk_bytes" "$ndk_sha1" "$ndk_sha256"
    printf 'Downwind commit: %s\nTarget: Android arm64-v8a API 29\n' "$(git -C "$repo_dir" rev-parse HEAD)"
    "$clang" --version
    "$bin/ld.lld" --version
} > "$evidence/provenance.txt"

# Match the upstream core source list. Deliberately omit quickjs-libc and the CLI.
sources=(quickjs.c dtoa.c libregexp.c libunicode.c)
command=("$clang" -D_GNU_SOURCE -DBUILDING_QJS_SHARED -DNDEBUG -Os -fPIC -fvisibility=hidden
    -ffunction-sections -fdata-sections -fstack-protector-strong -D_FORTIFY_SOURCE=2
    -shared -Wl,--no-undefined,--gc-sections,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack
    "-Wl,-soname,$name" "-Wl,--version-script,$script_dir/quickjs-evaluator.map"
    "${sources[@]/#/$source/}" -lm -o "$native/$name")
printf '%q ' "${command[@]}" > "$evidence/build-command.sh"
printf '\n' >> "$evidence/build-command.sh"
env -i "PATH=$PATH" LC_ALL=C TZ=UTC "${command[@]}" > "$evidence/build.log" 2>&1 || {
    tail -n 100 "$evidence/build.log" >&2
    die 'QuickJS core build failed.'
}

sed -nE 's/^[[:space:]]+(JS_[A-Za-z0-9_]+);$/\1/p' "$script_dir/quickjs-evaluator.map" | sort -u > "$evidence/expected-exports.txt"
"$bin/llvm-nm" -D --defined-only --format=posix "$native/$name" | awk '{print $1}' | sort -u > "$evidence/exports.txt"
diff -u "$evidence/expected-exports.txt" "$evidence/exports.txt"
"$bin/llvm-nm" -D --undefined-only --format=posix "$native/$name" > "$evidence/imports.txt"
if grep -Eq '^(__)?(dlopen|dlsym|socket|connect|execve|posix_spawn|fopen|open|openat|readlink)(@|[[:space:]]|$)' "$evidence/imports.txt"; then
    die 'Evaluator imports an unexpected host capability.'
fi
"$bin/llvm-strip" --strip-unneeded "$native/$name" > "$evidence/strip.log" 2>&1
bash "$script_dir/check-elf.sh" "$bin/llvm-readelf" "$native" "$evidence/elf" quickjs-evaluator \
    2>&1 | tee "$evidence/elf-check.log"

(
    cd -- "$stage"
    stat -c '%s %n' "lib/arm64-v8a/$name" > evidence/native-sizes.txt
    find . -type f ! -path './SHA256SUMS' -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
    sha256sum --check --strict SHA256SUMS
)
tar -C "$stage" -czf "$run/$artifact" .
mv -- "$run/$artifact" "$work_root/artifacts/$artifact"
sha256sum -- "$work_root/artifacts/$artifact"
