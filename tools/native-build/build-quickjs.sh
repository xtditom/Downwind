#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C TZ=UTC
umask 022

readonly quickjs_tag=v0.18.0
readonly quickjs_commit=d7215b0ad3fc2c562e8317fd9bca058fd4863804
readonly quickjs_url="https://codeload.github.com/quickjs-ng/quickjs/tar.gz/$quickjs_commit"
readonly quickjs_sha256=a49defe70cbcae9226d9fac025af116e87ebae2440dcff1ca3c80b79e1cdef0b
readonly ndk_version=28.2.13676358
readonly ndk_archive=android-ndk-r28c-linux.zip
readonly ndk_url="https://dl.google.com/android/repository/$ndk_archive"
readonly ndk_bytes=722261334
readonly ndk_sha1=a7b54a5de87fecd125a17d54f73c446199e72a64
readonly ndk_sha256=dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
readonly android_api=29
readonly artifact_name="quickjs-ng-${quickjs_tag#v}-android-arm64-api$android_api.tar.gz"

die() { printf 'Error: %s\n' "$*" >&2; exit 1; }

[[ $# -le 1 ]] || die 'Usage: bash tools/native-build/build-quickjs.sh [work-directory]'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || die 'Use a Linux x86-64 host.'
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$script_dir/../.." && pwd -P)
work_root=${1:-"$repo_dir/.native-work/quickjs-android"}

for tool in awk cmake curl find git gzip ninja sha1sum sha256sum stat tar unzip; do
    command -v "$tool" >/dev/null || die "Required host tool missing: $tool"
done
mkdir -p -- "$work_root"
work_root=$(cd -- "$work_root" && pwd -P)
[[ $work_root =~ ^[a-zA-Z0-9_./-]+$ ]] || die 'Use a work directory without spaces or shell metacharacters.'
free_kib=$(df -Pk "$work_root" | awk 'END {print $4}')
[[ $free_kib =~ ^[0-9]+$ ]] || die 'Could not determine available disk space.'
(( free_kib >= 6 * 1024 * 1024 )) || die "Need 6 GiB free under $work_root (available: $free_kib KiB)."
jobs=$(nproc)
if (( jobs > 4 )); then jobs=4; fi
jobs=${DOWNWIND_BUILD_JOBS:-$jobs}
[[ $jobs =~ ^[1-4]$ ]] || die 'DOWNWIND_BUILD_JOBS must be between 1 and 4.'

run_dir=$(mktemp -d "$work_root/run.XXXXXXXX")
inputs="$run_dir/inputs"
build="$run_dir/build"
stage="$run_dir/artifact"
evidence="$stage/evidence"
native_libs="$stage/lib/arm64-v8a"
mkdir -p -- "$inputs" "$build" "$evidence" "$native_libs" "$stage/licenses" "$work_root/artifacts"
printf 'Build work: %s\n' "$run_dir"

fetch() {
    curl --fail --show-error --silent --location --proto '=https' --proto-redir '=https' \
        --retry 3 --connect-timeout 30 --output "$2" "$1"
}

fetch "$quickjs_url" "$inputs/quickjs-source.tar.gz"
printf '%s  %s\n' "$quickjs_sha256" "$inputs/quickjs-source.tar.gz" | sha256sum --check --strict
fetch "$ndk_url" "$inputs/$ndk_archive"
[[ $(stat -c %s "$inputs/$ndk_archive") == "$ndk_bytes" ]] || die 'NDK archive size does not match the upstream release.'
printf '%s  %s\n' "$ndk_sha1" "$inputs/$ndk_archive" | sha1sum --check --strict
printf '%s  %s\n' "$ndk_sha256" "$inputs/$ndk_archive" | sha256sum --check --strict

tar -xzf "$inputs/quickjs-source.tar.gz" -C "$run_dir"
unzip -q "$inputs/$ndk_archive" -d "$run_dir"
source_dir="$run_dir/quickjs-$quickjs_commit"
ndk="$run_dir/android-ndk-r28c"
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
grep -Fxq "Pkg.Revision = $ndk_version" "$ndk/source.properties" || die 'Unexpected NDK package revision.'
[[ -f $source_dir/CMakeLists.txt && -f $ndk/build/cmake/android.toolchain.cmake ]] || die 'Expected build inputs are missing.'

cp -- "$ndk/source.properties" "$evidence/ndk-source.properties"
cp -- "$script_dir/build-quickjs.sh" "$script_dir/check-elf.sh" "$evidence/"
cp -- "$source_dir/LICENSE" "$stage/licenses/LICENSE"
awk '
    /^UNICODE LICENSE V3$/ { notice=1 }
    notice && /^[[:space:]]*\*\// { finished=1; exit }
    notice { print }
    END { if (!finished) exit 1 }
' "$source_dir/libunicode-table.h" > "$stage/licenses/UNICODE-LICENSE.txt"
{
    for file in qjs.c quickjs.c quickjs-libc.c libregexp.c libunicode.c dtoa.c cutils.h list.h repl.js standalone.js; do
        awk -v file="$file" '
            NR==1 && !/^\/\*/ { exit }
            NR==1 { printf "\n--- %s ---\n", file }
            { print }
            /\*\// { exit }
        ' "$source_dir/$file"
    done
} > "$stage/licenses/SOURCE-NOTICES.txt"

{
    printf 'QuickJS-NG tag: %s\nCommit: %s\nSource: %s\nSHA-256: %s\n' \
        "$quickjs_tag" "$quickjs_commit" "$quickjs_url" "$quickjs_sha256"
    printf 'Release: https://github.com/quickjs-ng/quickjs/releases/tag/%s\n' "$quickjs_tag"
    printf 'Tag metadata: https://api.github.com/repos/quickjs-ng/quickjs/git/ref/tags/%s\n' "$quickjs_tag"
    printf 'Origin checked during preparation: official GitHub HTTPS release and lightweight tag; commit unsigned.\n'
    printf 'Source archive SHA-256 was measured during preparation. No source publisher signature or attestation was verified.\n'
    printf 'Source patches: none\n'
    printf 'NDK: r28c (%s)\nSource: %s\nArchive bytes: %s\nUpstream SHA-1: %s\nSHA-256: %s\n' \
        "$ndk_version" "$ndk_url" "$ndk_bytes" "$ndk_sha1" "$ndk_sha256"
    printf 'NDK issuer evidence: Google HTTPS release and published digest. No detached publisher signature verified.\n'
    printf 'Target: arm64-v8a, Android API %s\n' "$android_api"
    printf 'Repository HEAD: %s\n' "$(git -C "$repo_dir" rev-parse HEAD)"
    uname -srm
    cat /etc/os-release
    df -Ph "$work_root"
    printf 'Build jobs: %s\n' "$jobs"
    "$toolchain/aarch64-linux-android$android_api-clang" --version
    "$toolchain/ld.lld" --version
    "$toolchain/llvm-readelf" --version
    cmake --version
    ninja --version
} > "$evidence/provenance.txt"

# Upstream CMake options can be overridden by environment variables. Start with a clean environment.
clean_env=(env -i "PATH=$PATH" LC_ALL=C TZ=UTC)
configure=(
    cmake -S "$source_dir" -B "$build" -G Ninja
    "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI=arm64-v8a "-DANDROID_PLATFORM=android-$android_api" -DANDROID_STL=none
    -DCMAKE_BUILD_TYPE=MinSizeRel -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DCMAKE_SKIP_RPATH=ON
    '-DCMAKE_EXE_LINKER_FLAGS=-pie -Wl,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack'
    -DBUILD_SHARED_LIBS=OFF -DQJS_BUILD_CLI_STATIC=OFF -DQJS_BUILD_LIBC=ON -DQJS_DISABLE_PARSER=OFF
    -DQJS_BUILD_CLI_WITH_MIMALLOC=OFF -DQJS_BUILD_CLI_WITH_STATIC_MIMALLOC=OFF
    -DQJS_BUILD_EXAMPLES=OFF -DQJS_ENABLE_INSTALL=OFF
)

run_logged() {
    local log=$1
    shift
    printf 'Writing %s\n' "$log"
    if ! "$@" > "$log" 2>&1; then
        tail -n 100 "$log" >&2
        die "Command failed. Full log: $log"
    fi
}

printf '%q ' "${configure[@]}" > "$evidence/configure-command.sh"
printf '\n' >> "$evidence/configure-command.sh"
run_logged "$evidence/configure.log" "${clean_env[@]}" "${configure[@]}"
cp -- "$build/CMakeCache.txt" "$evidence/"
if [[ -f $build/CMakeFiles/CMakeConfigureLog.yaml ]]; then
    cp -- "$build/CMakeFiles/CMakeConfigureLog.yaml" "$evidence/"
fi
"${clean_env[@]}" ninja -C "$build" -t commands qjs_exe > "$evidence/target-commands.txt"
run_logged "$evidence/build.log" "${clean_env[@]}" cmake --build "$build" --target qjs_exe --parallel "$jobs" --verbose
run_logged "$evidence/strip.log" "$toolchain/llvm-strip" --strip-unneeded "$build/qjs"
install -m 0755 -- "$build/qjs" "$native_libs/libqjs.so"
bash "$script_dir/check-elf.sh" "$toolchain/llvm-readelf" "$native_libs" "$evidence/elf" quickjs \
    2>&1 | tee "$evidence/elf-check.log"

(
    cd -- "$stage"
    stat -c '%s %n' lib/arm64-v8a/libqjs.so > evidence/native-sizes.txt
    find . -type f ! -path './SHA256SUMS' -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
    sha256sum --check --strict SHA256SUMS
)
tar -C "$stage" -czf "$run_dir/$artifact_name" .
mv -f -- "$run_dir/$artifact_name" "$work_root/artifacts/$artifact_name"
printf 'Artifact: %s (%s bytes)\n' "$work_root/artifacts/$artifact_name" \
    "$(stat -c %s "$work_root/artifacts/$artifact_name")"
sha256sum -- "$work_root/artifacts/$artifact_name"
