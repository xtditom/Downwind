#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C TZ=UTC
umask 022

readonly openssl_version=3.5.10
readonly openssl_archive="openssl-$openssl_version.tar.gz"
readonly openssl_url="https://github.com/openssl/openssl/releases/download/openssl-$openssl_version/$openssl_archive"
readonly openssl_sha256=809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03
readonly openssl_key_url=https://openssl-library.org/source/pubkeys.asc
readonly openssl_primary=B146647E45A7B33947AB226B2A2C87D161692D40
readonly openssl_signer=C46ED3F2CBEFDA1FDAADA44264ED7B1DCCE71CB2
readonly recipe_commit=5521f2c16ee87dd7f9d081421351f675fac2ee45
readonly recipe_url="https://raw.githubusercontent.com/beeware/cpython-android-source-deps/$recipe_commit"
readonly soname_sha256=fca14d7d5e81d811f793ceae1c27e35367edf91b4b0cdf76b6d54bc084205e2d
readonly recipe_license_sha256=5ed9f6b90e2e69eb71741252a152b64c816da9fa461add29e73daeae83731e2e
readonly python_archive=python-3.14.10-aarch64-linux-android.tar.gz
readonly python_url="https://www.python.org/ftp/python/3.14.10/$python_archive"
readonly python_sha256=423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b
readonly ndk_version=28.2.13676358
readonly ndk_archive=android-ndk-r28c-linux.zip
readonly ndk_url="https://dl.google.com/android/repository/$ndk_archive"
readonly ndk_bytes=722261334
readonly ndk_sha1=a7b54a5de87fecd125a17d54f73c446199e72a64
readonly ndk_sha256=dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
readonly android_api=29
readonly artifact_name="openssl-$openssl_version-android-arm64-api$android_api.tar.gz"

die() { printf 'Error: %s\n' "$*" >&2; exit 1; }

[[ $# -le 1 ]] || die 'Usage: bash tools/native-build/build-openssl.sh [work-directory]'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || die 'Use a Linux x86-64 host.'
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$script_dir/../.." && pwd -P)
work_root=${1:-"$repo_dir/.native-work/openssl-android"}

for tool in awk cmp comm curl find git gpg gzip make patch perl sha1sum sha256sum stat tar unzip; do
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
baseline="$run_dir/baseline"
stage="$run_dir/artifact"
evidence="$stage/evidence"
native_libs="$stage/lib/arm64-v8a"
mkdir -p -- "$inputs" "$baseline" "$evidence/patches" "$native_libs/ossl-modules" \
    "$native_libs/engines-3" "$stage/licenses" "$work_root/artifacts"
printf 'Build work: %s\n' "$run_dir"

fetch() {
    curl --fail --show-error --silent --location --proto '=https' --proto-redir '=https' \
        --retry 3 --connect-timeout 30 --output "$2" "$1"
}

check_sha256() {
    printf '%s  %s\n' "$1" "$2" | sha256sum --check --strict
}

fetch "$openssl_url" "$inputs/$openssl_archive"
fetch "$openssl_url.asc" "$evidence/$openssl_archive.asc"
fetch "$openssl_key_url" "$evidence/openssl-pubkeys.asc"
check_sha256 "$openssl_sha256" "$inputs/$openssl_archive"

keyring="$run_dir/gnupg"
mkdir -m 0700 -- "$keyring"
gpg_cmd=(gpg --no-options --homedir "$keyring" --batch --no-auto-key-retrieve)
"${gpg_cmd[@]}" --import "$evidence/openssl-pubkeys.asc"
"${gpg_cmd[@]}" --status-fd 1 --verify "$evidence/$openssl_archive.asc" "$inputs/$openssl_archive" \
    > "$evidence/openssl-signature.txt"
awk -v signer="$openssl_signer" -v primary="$openssl_primary" '
    $1 == "[GNUPG:]" && $2 == "VALIDSIG" && $3 == signer && $10 == "10" && $12 == primary { valid++ }
    $1 == "[GNUPG:]" && $2 ~ /^(REVKEYSIG|BADSIG|ERRSIG)$/ { bad++ }
    END { exit !(valid == 1 && !bad) }
' "$evidence/openssl-signature.txt" || die 'OpenSSL signature has an unexpected publisher, signer or digest algorithm.'

fetch "$recipe_url/openssl/soname-3.patch" "$evidence/patches/soname-3.patch"
check_sha256 "$soname_sha256" "$evidence/patches/soname-3.patch"
fetch "$recipe_url/LICENSE" "$stage/licenses/BeeWare-LICENSE"
check_sha256 "$recipe_license_sha256" "$stage/licenses/BeeWare-LICENSE"
cp -- "$script_dir/openssl-android-afalg.patch" "$evidence/patches/"

fetch "$python_url" "$inputs/$python_archive"
check_sha256 "$python_sha256" "$inputs/$python_archive"
fetch "$ndk_url" "$inputs/$ndk_archive"
[[ $(stat -c %s "$inputs/$ndk_archive") == "$ndk_bytes" ]] || die 'NDK archive size does not match the upstream release.'
printf '%s  %s\n' "$ndk_sha1" "$inputs/$ndk_archive" | sha1sum --check --strict
check_sha256 "$ndk_sha256" "$inputs/$ndk_archive"

modules=(ossl-modules/legacy.so engines-3/afalg.so engines-3/capi.so engines-3/loader_attic.so engines-3/padlock.so)
python_members=(libcrypto_python.so libssl_python.so libcrypto.so libssl.so libpython3.14.so
    python3.14/lib-dynload/_ssl.cpython-314-aarch64-linux-android.so
    python3.14/lib-dynload/_hashlib.cpython-314-aarch64-linux-android.so "${modules[@]}")
tar -xzf "$inputs/$python_archive" -C "$baseline" "${python_members[@]/#/.\/prefix\/lib\/}"
baseline_libs="$baseline/prefix/lib"
cmp -s "$baseline_libs/libcrypto.so" "$baseline_libs/libcrypto_python.so" || die 'Unexpected CPython crypto linker alias.'
cmp -s "$baseline_libs/libssl.so" "$baseline_libs/libssl_python.so" || die 'Unexpected CPython SSL linker alias.'
tar -xzf "$inputs/$openssl_archive" -C "$run_dir"
unzip -q "$inputs/$ndk_archive" -d "$run_dir"

source_dir="$run_dir/openssl-$openssl_version"
ndk="$run_dir/android-ndk-r28c"
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
grep -Fxq "Pkg.Revision = $ndk_version" "$ndk/source.properties" || die 'Unexpected NDK package revision.'

cp -- "$source_dir/LICENSE.txt" "$source_dir/ACKNOWLEDGEMENTS.md" "$stage/licenses/"
cp -- "$ndk/source.properties" "$evidence/ndk-source.properties"
cp -- "$script_dir/build-openssl.sh" "$script_dir/check-elf.sh" "$script_dir/check-openssl-abi.sh" "$evidence/"
{
    printf 'OpenSSL source: %s\nPublished SHA-256: %s\nRelease primary key: %s\nRelease signing subkey: %s\n' \
        "$openssl_url" "$openssl_sha256" "$openssl_primary" "$openssl_signer"
    printf 'Key distribution: %s\nBeeWare openssl-3.5.9-0 commit: %s\nNaming patch SHA-256: %s\n' \
        "$openssl_key_url" "$recipe_commit" "$soname_sha256"
    printf 'PSF ABI baseline: %s\nSHA-256: %s\nPinned to the previously Sigstore-verified embedding input.\n' \
        "$python_url" "$python_sha256"
    printf 'NDK: r28c (%s)\nSource: %s\nArchive bytes: %s\nUpstream SHA-1: %s\nSHA-256: %s\n' \
        "$ndk_version" "$ndk_url" "$ndk_bytes" "$ndk_sha1" "$ndk_sha256"
    printf 'NDK issuer evidence: official Google HTTPS release digest; no detached signature verified.\n'
    printf 'Target: arm64-v8a, Android API %s\nRepository HEAD: %s\nBuild jobs: %s\n' \
        "$android_api" "$(git -C "$repo_dir" rev-parse HEAD)" "$jobs"
    uname -srm
    cat /etc/os-release
    df -Ph "$work_root"
    "$toolchain/aarch64-linux-android$android_api-clang" --version
    "$toolchain/ld.lld" --version
    "$toolchain/llvm-readelf" --version
    perl --version
    make --version
    gpg --version
    (cd -- "$baseline_libs" && sha256sum -- "${python_members[@]}")
} > "$evidence/provenance.txt"

run_logged() {
    local log=$1
    shift
    printf 'Writing %s\n' "$log"
    if ! "$@" > "$log" 2>&1; then
        tail -n 100 "$log" >&2
        die "Command failed. Full log: $log"
    fi
}

cd -- "$source_dir"
run_logged "$evidence/soname-patch.log" patch -p1 --fuzz=0 --batch --forward -i "$evidence/patches/soname-3.patch"
run_logged "$evidence/afalg-patch.log" patch -p1 --fuzz=0 --batch --forward -i "$evidence/patches/openssl-android-afalg.patch"

build_env=(env -i "PATH=$toolchain:$PATH" LC_ALL=C TZ=UTC "ANDROID_NDK_ROOT=$ndk")
configure=(perl Configure android-arm64 "-D__ANDROID_API__=$android_api" -D__BIONIC_NO_PAGE_SIZE_MACRO
    shared enable-afalgeng no-tests --prefix=/usr/local --openssldir=/usr/local/ssl --libdir=lib
    -Wl,--build-id=sha1 -Wl,--no-rosegment -Wl,--no-undefined
    -Wl,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack -latomic -lm)
printf '%q ' "${configure[@]}" > "$evidence/configure-command.sh"
printf '\n' >> "$evidence/configure-command.sh"
run_logged "$evidence/configure.log" "${build_env[@]}" "${configure[@]}"
run_logged "$evidence/configdata.txt" "${build_env[@]}" perl configdata.pm --dump
# These targets start separate recursive makes with overlapping prerequisites.
run_logged "$evidence/build-libs.log" "${build_env[@]}" make -j "$jobs" build_libs
run_logged "$evidence/build-modules.log" "${build_env[@]}" make -j "$jobs" build_modules

install -m 0755 -- libcrypto_python.so libssl_python.so "$native_libs/"
install -m 0755 -- providers/legacy.so "$native_libs/ossl-modules/"
for module in afalg capi loader_attic padlock; do
    install -m 0755 -- "engines/$module.so" "$native_libs/engines-3/"
done
bash "$script_dir/check-elf.sh" "$toolchain/llvm-readelf" "$native_libs" "$evidence/elf" openssl \
    2>&1 | tee "$evidence/elf-check.log"
bash "$script_dir/check-openssl-abi.sh" "$toolchain/llvm-readelf" "$baseline_libs" "$native_libs" "$evidence/abi" \
    2>&1 | tee "$evidence/abi-check.log"

(
    cd -- "$stage"
    find lib -type f -printf '%s %p\n' | sort -k2 > evidence/native-sizes.txt
    find . -type f ! -path './SHA256SUMS' -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
    sha256sum --check --strict SHA256SUMS
)
tar -C "$stage" -czf "$run_dir/$artifact_name" .
mv -f -- "$run_dir/$artifact_name" "$work_root/artifacts/$artifact_name"
printf 'Artifact: %s (%s bytes)\n' "$work_root/artifacts/$artifact_name" \
    "$(stat -c %s "$work_root/artifacts/$artifact_name")"
sha256sum -- "$work_root/artifacts/$artifact_name"
