#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C TZ=UTC
umask 022

die() { printf 'Node Android build failed: %s\n' "$*" >&2; exit 1; }

[[ $# -le 1 ]] || die 'Usage: bash tools/native-build/build-node-android.sh [work-directory]'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || die 'Use a Linux x86-64 host.'
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$script_dir/../.." && pwd -P)
# shellcheck source=tools/native-build/node-android-pins.sh
source "$script_dir/node-android-pins.sh"
work_root=${1:-"$repo_dir/.native-work/node-android-$node_version"}
for tool in awk bash comm curl df find git gpg gzip make python3.12 realpath sha1sum sha256sum sort stat tar tee unzip xargs xz; do
    command -v "$tool" >/dev/null || die "Required host tool missing: $tool"
done
[[ -x /usr/bin/time ]] || die 'GNU time is required.'
[[ -x /usr/bin/g++ ]] || die '/usr/bin/g++ is required to locate the native Linux libatomic.'
mkdir -p -- "$work_root"
work_root=$(cd -- "$work_root" && pwd -P)
[[ $work_root =~ ^[a-zA-Z0-9_./-]+$ ]] || die 'Use a work directory without spaces or shell metacharacters.'
free_kib=$(df -Pk "$work_root" | awk 'END {print $4}')
[[ $free_kib =~ ^[0-9]+$ ]] && (( free_kib >= 10 * 1024 * 1024 )) || die 'Need at least 10 GiB free.'

run=$(mktemp -d "$work_root/run.XXXXXXXX")
stage="$run/artifact"
native="$stage/lib/arm64-v8a"
evidence="$stage/evidence"
mkdir -p -- "$native" "$evidence" "$stage/include" "$stage/licenses" "$work_root/artifacts" "$run/build-home"
printf 'Build work: %s\n' "$run"

run_logged() {
    local log=$1
    shift
    "$@" 2>&1 | tee "$log"
}

fetch() {
    curl --fail --show-error --silent --location --proto '=https' --proto-redir '=https' \
        --retry 2 --connect-timeout 30 --max-time 300 --output "$2" "$1"
}

source_name="node-v$node_version.tar.xz"
archive_name="node-android-$node_version-arm64-api$android_api.tar.gz"
release_url="https://nodejs.org/dist/v$node_version"
key_url="https://raw.githubusercontent.com/nodejs/release-keys/$node_keys_revision/keys/$node_signer.asc"
ndk_url="https://dl.google.com/android/repository/$ndk_archive"
verify_inputs() {
    local gnupg="$run/gnupg"
    mkdir -m 700 -- "$gnupg"
    local gpg_cmd=(gpg --homedir "$gnupg" --no-options --batch --no-auto-key-retrieve)
    fetch "$key_url" "$run/signer.asc"
    printf '%s  %s\n' "$node_key_sha256" "$run/signer.asc" | sha256sum --check --strict
    "${gpg_cmd[@]}" --import "$run/signer.asc"
    "${gpg_cmd[@]}" --with-colons --fingerprint --list-keys |
        awk -F: -v signer="$node_signer" '
            $1 == "pub" { keys++; primary=1 }
            $1 == "fpr" && primary { fingerprint=$10; primary=0 }
            END { exit !(keys == 1 && fingerprint == signer) }'
    fetch "$release_url/SHASUMS256.txt.asc" "$run/SHASUMS256.txt.asc"
    "${gpg_cmd[@]}" --status-fd 1 --output "$run/SHASUMS256.txt" \
        --decrypt "$run/SHASUMS256.txt.asc" > "$evidence/signature.txt"
    awk -v signer="$node_signer" '
        $1 == "[GNUPG:]" && $2 == "VALIDSIG" { count++; valid=($3 == signer && $NF == signer) }
        END { exit !(count == 1 && valid) }' "$evidence/signature.txt" ||
        die 'Release signature did not match the pinned signing identity.'
    awk -v name="$source_name" -v hash="$node_source_sha256" '
        $2 == name { count++; valid=(NF == 2 && $1 == hash) }
        END { exit !(count == 1 && valid) }' "$run/SHASUMS256.txt" ||
        die 'Authenticated source digest did not match the pin.'
    fetch "$release_url/$source_name" "$run/$source_name"
    [[ $(stat -c %s "$run/$source_name") == "$node_source_bytes" ]] || die 'Node source archive size mismatch.'
    printf '%s  %s\n' "$node_source_sha256" "$run/$source_name" | sha256sum --check --strict

    fetch "$ndk_url" "$run/$ndk_archive"
    [[ $(stat -c %s "$run/$ndk_archive") == "$ndk_bytes" ]] || die 'NDK archive size mismatch.'
    printf '%s  %s\n' "$ndk_sha1" "$run/$ndk_archive" | sha1sum --check --strict
    printf '%s  %s\n' "$ndk_sha256" "$run/$ndk_archive" | sha256sum --check --strict
}
run_logged "$evidence/verification.log" verify_inputs
tar -xJf "$run/$source_name" -C "$run"
unzip -q "$run/$ndk_archive" -d "$run"
node_src="$run/node-v$node_version"
ndk="$run/android-ndk-r28c"
llvm="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
bin="$llvm/bin"
grep -Fxq "Pkg.Revision = $ndk_version" "$ndk/source.properties" || die 'Unexpected NDK revision.'
[[ -f $ndk/sources/android/cpufeatures/cpu-features.c ]] || die 'Pinned NDK CPU feature source missing.'

apply_patches() {
    # Ignore any enclosing checkout and any global Git configuration.
    cd -- "$node_src"
    export GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null GIT_CEILING_DIRECTORIES="$run"
    unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
    for name in node-android-compat.patch node-android-downwind.patch; do
        printf 'Checking %s\n' "$name"
        git apply --check --verbose --whitespace=error-all "$script_dir/$name"
        git apply --verbose --whitespace=error-all "$script_dir/$name"
    done
}
run_logged "$evidence/patch.log" apply_patches

target="$bin/aarch64-linux-android$android_api"
host_cc=("$bin/clang" --target=x86_64-linux-gnu)
host_cxx=("$bin/clang++" --target=x86_64-linux-gnu)
host_link=("${host_cxx[@]}" "-L$run/host-link")
build_env=(env -i "PATH=$bin:/usr/bin:/bin" "HOME=$run/build-home" LC_ALL=C TZ=UTC
    "CC=$target-clang" "CXX=$target-clang++" "CC_target=$target-clang" "CXX_target=$target-clang++"
    "LINK_target=$target-clang++" "AR_target=$bin/llvm-ar"
    "CC_host=${host_cc[*]}" "CXX_host=${host_cxx[*]}" "LINK_host=${host_link[*]}" "AR_host=$bin/llvm-ar"
    "GYP_DEFINES=OS=android host_os=linux android_ndk_path=$ndk android_target_arch=arm64")

check_host_atomic_link() {
    local host_atomic report
    local override="$run/host-link/libatomic.so"
    local probe="$run/host-atomic-probe" trace="$run/host-atomic-link.txt"
    host_atomic=$("${build_env[@]}" /usr/bin/g++ -print-file-name=libatomic.so) ||
        die 'Unable to locate GNU host libatomic.so.'
    [[ $host_atomic == /* && -f $host_atomic && -r $host_atomic ]] ||
        die 'GNU host libatomic.so did not resolve to an absolute, readable file.'
    host_atomic=$(realpath -e -- "$host_atomic")
    printf 'GNU host libatomic: %s\n' "$host_atomic"
    report=$("$bin/llvm-readelf" --wide --file-header --dynamic-table --dyn-syms "$host_atomic") ||
        die 'Unable to inspect GNU host libatomic.so.'
    grep -Eq 'Class:[[:space:]]+ELF64$' <<< "$report" &&
        grep -Eq 'Type:[[:space:]]+DYN([[:space:]]|$)' <<< "$report" &&
        grep -Eq 'Machine:[[:space:]]+Advanced Micro Devices X86-64$' <<< "$report" &&
        grep -Eq '\(SONAME\).*\[libatomic\.so\.1\]' <<< "$report" &&
        grep -Eq '\(NEEDED\).*\[libc\.so\.6\]' <<< "$report" ||
        die 'Expected an x86-64 GNU/Linux libatomic shared library with SONAME libatomic.so.1.'
    awk '$5=="GLOBAL" && $6=="DEFAULT" && $7!="UND" && $8=="__atomic_compare_exchange@@LIBATOMIC_1.0" { found=1 }
         END { exit !found }' <<< "$report" ||
        die 'GNU host libatomic.so does not define the versioned atomic symbol.'

    # Give only libatomic precedence over the NDK linker script for host links.
    mkdir -- "$run/host-link"
    ln -s -- "$host_atomic" "$override"
    cat > "$probe.c" <<'EOF'
struct triple { char bytes[3]; };
static struct triple value;

int main(void) {
    struct triple expected = {{0, 0, 0}};
    struct triple desired = {{1, 2, 3}};
    return !__atomic_compare_exchange(&value, &expected, &desired, 0,
                                      __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
}
EOF
    # Three bytes force the generic runtime call used by the V8 host objects.
    "${build_env[@]}" "${host_cc[@]}" -O2 -fPIC -Wno-atomic-alignment -c "$probe.c" -o "$probe.o"
    "$bin/llvm-nm" --undefined-only "$probe.o" |
        awk '$1=="U" && $2=="__atomic_compare_exchange" { found=1 } END { exit !found }' ||
        die 'The host atomic probe did not emit __atomic_compare_exchange.'
    "${build_env[@]}" "${host_link[@]}" -rdynamic -fPIC -m64 -pthread -o "$probe" \
        -Wl,--trace-symbol=__atomic_compare_exchange "$probe.o" -latomic 2>&1 | tee "$trace" ||
        die 'Host atomic probe failed to link.'
    grep -Fxq "$override: shared definition of __atomic_compare_exchange" "$trace" ||
        die 'Host atomic probe resolved the symbol from an unexpected library.'
    report=$("$bin/llvm-readelf" --wide --dynamic-table --dyn-syms "$probe")
    grep -Eq '\(NEEDED\).*\[libatomic\.so\.1\]' <<< "$report" &&
        awk '$7=="UND" && $8=="__atomic_compare_exchange@LIBATOMIC_1.0" { found=1 }
             END { exit !found }' <<< "$report" ||
        die 'Host atomic probe did not record the expected library dependency and symbol version.'
    printf 'Host atomic link preflight passed.\n'
}
run_logged "$evidence/host-link-preflight.log" check_host_atomic_link
run_logged "$evidence/abi-preflight.log" bash "$script_dir/test-node-android-abi.sh" \
    "$bin" "$llvm/sysroot/usr/lib/aarch64-linux-android/$android_api"

{
    printf 'Downwind commit: %s\n' "$(git -C "$repo_dir" rev-parse HEAD)"
    printf 'Source: %s/%s\nRelease commit: %s\nSigner key: %s\n' "$release_url" "$source_name" "$node_release_commit" "$key_url"
    printf 'Mobile recipe reference: https://github.com/Fogtape/nodejs-mobile/tree/%s\n' "$mobile_recipe_revision"
    printf 'NDK: %s (%s)\nTarget: Android arm64-v8a API %s\nParallel build jobs: %s\n' "$ndk_url" "$ndk_version" "$android_api" "$jobs"
    printf 'Runner image: %s %s\n' "${ImageOS:-local}" "${ImageVersion:-local}"
    uname -sr
    python3.12 --version
    make --version
    "$target-clang" --version
    /usr/bin/ld --version
    sha256sum "$script_dir"/node-android-{compat.patch,downwind.patch,pins.sh}
} > "$evidence/provenance.txt"
cp -- "$run/SHASUMS256.txt.asc" "$run/signer.asc" "$ndk/source.properties" "$evidence/"
cp -- "$script_dir"/node-android-{compat.patch,downwind.patch,pins.sh} "$evidence/"
cp -- "$script_dir"/{build-node-android.sh,check-node-android-abi.sh,test-node-android-abi.sh,check-elf.sh} "$evidence/"
cp -- "$node_src/LICENSE" "$stage/licenses/Node-LICENSE"
cp -- "$node_src/deps/nbytes/LICENSE" "$stage/licenses/nbytes-LICENSE"
cp -- "$ndk/sources/android/cpufeatures/NOTICE" "$stage/licenses/NDK-cpufeatures-NOTICE"
cp -- "$ndk/NOTICE" "$ndk/NOTICE.toolchain" "$stage/licenses/"
cp -- "$script_dir/node-android-NOTICE.txt" "$stage/licenses/"

(
    cd -- "$node_src"
    run_logged "$evidence/configure.log" "${build_env[@]}" python3.12 ./configure.py \
        --dest-cpu=arm64 --dest-os=android --cross-compiling --shared \
        --without-node-snapshot --without-ssl --without-inspector --without-node-options \
        --without-npm --without-corepack --with-intl=full-icu --download=none
    cp -- config.gypi "$evidence/"
    run_logged "$evidence/build.log" /usr/bin/time -v -o "$evidence/build-time.txt" \
        "${build_env[@]}" make -C out BUILDTYPE=Release V=1 -j "$jobs" libnode
)
lib="$node_src/out/Release/libnode.so"
[[ -f $lib && ! -L $lib ]] || die 'Release shared library missing from the expected GYP output.'
run_logged "$evidence/strip.log" "$bin/llvm-strip" --strip-unneeded -o "$native/libnode.so" "$lib"
cp -R -- "$node_src/deps/v8/include/." "$stage/include/"
run_logged "$evidence/elf-check.log" bash "$script_dir/check-elf.sh" \
    "$bin/llvm-readelf" "$native" "$evidence/elf" node-android
run_logged "$evidence/abi-check.log" bash "$script_dir/check-node-android-abi.sh" \
    "$bin" "$llvm/sysroot/usr/lib/aarch64-linux-android/$android_api" "$native/libnode.so" "$evidence"
stat -c 'Stripped libnode.so: %s bytes' "$native/libnode.so" | tee "$evidence/size.txt"

(
    cd -- "$stage"
    find . -type f -print0 | sort -z | xargs -0 sha256sum > "$run/SHA256SUMS"
    mv -- "$run/SHA256SUMS" SHA256SUMS
    sha256sum --check --strict SHA256SUMS
    tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner -cf - . |
        gzip -n > "$run/$archive_name"
)
mv -- "$run/$archive_name" "$work_root/artifacts/$archive_name"
(cd -- "$work_root/artifacts"; sha256sum "$archive_name" | tee "$archive_name.sha256")
