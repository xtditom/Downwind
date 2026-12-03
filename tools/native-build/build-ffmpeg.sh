#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C TZ=UTC
umask 022

readonly ffmpeg_version=8.1.4
readonly ffmpeg_archive="ffmpeg-$ffmpeg_version.tar.xz"
readonly ffmpeg_url="https://ffmpeg.org/releases/$ffmpeg_archive"
readonly ffmpeg_key_url=https://ffmpeg.org/ffmpeg-devel.asc
readonly ffmpeg_fingerprint=FCF986EA15E6E293A5644F10B4322F04D67658D8
readonly ffmpeg_sha256=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
readonly ndk_version=28.2.13676358
readonly ndk_archive=android-ndk-r28c-linux.zip
readonly ndk_url="https://dl.google.com/android/repository/$ndk_archive"
readonly ndk_bytes=722261334
readonly ndk_sha1=a7b54a5de87fecd125a17d54f73c446199e72a64
readonly ndk_sha256=dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
readonly android_api=29
readonly artifact_name="ffmpeg-$ffmpeg_version-android-arm64-api$android_api.tar.gz"

die() { printf 'Error: %s\n' "$*" >&2; exit 1; }

[[ $# -le 1 ]] || die 'Usage: bash tools/native-build/build-ffmpeg.sh [work-directory]'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || die 'Use a Linux x86-64 host.'
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$script_dir/../.." && pwd -P)
work_root=${1:-"$repo_dir/.native-work/ffmpeg-android"}

for tool in awk curl find gcc git gpg gzip make sha1sum sha256sum stat tar unzip xz; do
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
prefix="$run_dir/install"
stage="$run_dir/artifact"
evidence="$stage/evidence"
native_libs="$stage/lib/arm64-v8a"
mkdir -p -- "$inputs" "$build" "$prefix" "$evidence" "$native_libs" "$stage/licenses" "$work_root/artifacts"
printf 'Build work: %s\n' "$run_dir"

fetch() {
    curl --fail --show-error --silent --location --proto '=https' --proto-redir '=https' \
        --retry 3 --connect-timeout 30 --output "$2" "$1"
}

fetch "$ffmpeg_url" "$inputs/$ffmpeg_archive"
fetch "$ffmpeg_url.asc" "$evidence/$ffmpeg_archive.asc"
fetch "$ffmpeg_key_url" "$evidence/ffmpeg-devel.asc"
printf '%s  %s\n' "$ffmpeg_sha256" "$inputs/$ffmpeg_archive" | sha256sum --check --strict

keyring="$run_dir/gnupg"
mkdir -m 0700 -- "$keyring"
gpg_cmd=(gpg --no-options --homedir "$keyring" --batch)
"${gpg_cmd[@]}" --with-colons --show-keys "$evidence/ffmpeg-devel.asc" > "$evidence/ffmpeg-key.txt"
awk -F: -v expected="$ffmpeg_fingerprint" '
    $1 == "pub" { primary_count++ }
    $1 == "fpr" && first == "" { first = $10 }
    END { exit !(primary_count == 1 && first == expected) }
' "$evidence/ffmpeg-key.txt" || die 'Unexpected FFmpeg release key fingerprint.'
"${gpg_cmd[@]}" --import "$evidence/ffmpeg-devel.asc"
"${gpg_cmd[@]}" --status-fd 1 --verify "$evidence/$ffmpeg_archive.asc" "$inputs/$ffmpeg_archive" \
    > "$evidence/ffmpeg-signature.txt"
awk -v expected="$ffmpeg_fingerprint" '
    $1 == "[GNUPG:]" && $2 == "VALIDSIG" && $3 == expected && $12 == expected { valid++ }
    END { exit !(valid == 1) }
' "$evidence/ffmpeg-signature.txt" || die 'FFmpeg release signature has an unexpected signer.'

fetch "$ndk_url" "$inputs/$ndk_archive"
[[ $(stat -c %s "$inputs/$ndk_archive") == "$ndk_bytes" ]] || die 'NDK archive size does not match the upstream release.'
printf '%s  %s\n' "$ndk_sha1" "$inputs/$ndk_archive" | sha1sum --check --strict
printf '%s  %s\n' "$ndk_sha256" "$inputs/$ndk_archive" | sha256sum --check --strict

tar -xJf "$inputs/$ffmpeg_archive" -C "$run_dir"
unzip -q "$inputs/$ndk_archive" -d "$run_dir"
source_dir="$run_dir/ffmpeg-$ffmpeg_version"
ndk="$run_dir/android-ndk-r28c"
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
grep -Fxq "Pkg.Revision = $ndk_version" "$ndk/source.properties" || die 'Unexpected NDK package revision.'
export DOWNWIND_NDK_CC="$toolchain/aarch64-linux-android$android_api-clang"
[[ -x $DOWNWIND_NDK_CC && -x $toolchain/llvm-readelf ]] || die 'Expected NDK LLVM tools are missing.'

cp -- "$ndk/source.properties" "$evidence/ndk-source.properties"
cp -- "$script_dir/build-ffmpeg.sh" "$script_dir/android-link.sh" "$script_dir/check-elf.sh" "$evidence/"
cp -- "$source_dir/COPYING.LGPLv2.1" "$source_dir/LICENSE.md" "$stage/licenses/"
install -m 0755 -- "$script_dir/android-link.sh" "$run_dir/android-link.sh"
{
    printf 'FFmpeg and FFprobe: %s\nSource: %s\nSHA-256: %s\n' "$ffmpeg_version" "$ffmpeg_url" "$ffmpeg_sha256"
    printf 'Signature: %s.asc\nRelease key: %s\nRelease key fingerprint: %s\n' "$ffmpeg_url" "$ffmpeg_key_url" "$ffmpeg_fingerprint"
    printf 'FFmpeg publisher verification: detached signature checked against the pinned upstream fingerprint.\n'
    printf 'FFmpeg source patches: none\n'
    printf 'NDK: r28c (%s)\nSource: %s\nArchive bytes: %s\nUpstream SHA-1: %s\nSHA-256: %s\n' \
        "$ndk_version" "$ndk_url" "$ndk_bytes" "$ndk_sha1" "$ndk_sha256"
    printf 'NDK issuer evidence: Google HTTPS release and published digest. No detached publisher signature verified.\n'
    printf 'Target: arm64-v8a, Android API %s\n' "$android_api"
    printf 'Repository HEAD: %s\n' "$(git -C "$repo_dir" rev-parse HEAD)"
    uname -srm
    cat /etc/os-release
    df -Ph "$work_root"
    printf 'Build jobs: %s\n' "$jobs"
    "$DOWNWIND_NDK_CC" --version
    "$toolchain/ld.lld" --version
    "$toolchain/llvm-readelf" --version
    gcc --version
    make --version
    gpg --version
} > "$evidence/provenance.txt"

configure=(
    "$source_dir/configure"
    "--prefix=$prefix"
    --arch=aarch64 --target-os=android --enable-cross-compile
    "--cc=$DOWNWIND_NDK_CC" "--ld=$run_dir/android-link.sh"
    "--ar=$toolchain/llvm-ar" "--ranlib=$toolchain/llvm-ranlib"
    "--nm=$toolchain/llvm-nm" "--strip=$toolchain/llvm-strip"
    --pkg-config=false
    --disable-everything --disable-autodetect --disable-network
    --disable-gpl --disable-version3 --disable-nonfree
    --disable-static --enable-shared --enable-pic --enable-small
    --disable-avdevice --disable-ffplay --disable-doc --disable-debug
    --enable-ffmpeg --enable-ffprobe
    --enable-protocol=file,pipe
    --enable-demuxer=mov,matroska,aac,ogg,mpegts
    --enable-muxer=mp4,ipod,matroska,webm,adts,opus
    --enable-decoder=h264,aac,vp9,opus --enable-encoder=aac
    --enable-parser=h264,aac,vp9,opus
    --enable-bsf=aac_adtstoasc,extract_extradata,setts,vp9_superframe
    --enable-filter=aresample
)

run_logged() {
    local log=$1
    shift
    printf 'Running %s (%s)\n' "${1##*/}" "$log"
    if ! "$@" > "$log" 2>&1; then
        tail -n 100 "$log" >&2
        die "Command failed. Full log: $log"
    fi
}

cd -- "$build"
printf '%q ' "${configure[@]}" > "$evidence/configure-command.sh"
printf '\n' >> "$evidence/configure-command.sh"
run_logged "$evidence/configure.log" "${configure[@]}"
cp -- config.h config_components.h ffbuild/config.mak ffbuild/config.log "$evidence/"
awk '$1 == "#define" && $2 ~ /^CONFIG_/ && $3 == 1 { print $2 }' config.h config_components.h \
    | sort -u > "$evidence/enabled-components.txt"

for component in FFMPEG FFPROBE SHARED \
    FILE_PROTOCOL PIPE_PROTOCOL MOV_DEMUXER MATROSKA_DEMUXER AAC_DEMUXER OGG_DEMUXER MPEGTS_DEMUXER \
    MP4_MUXER IPOD_MUXER MATROSKA_MUXER WEBM_MUXER ADTS_MUXER OPUS_MUXER \
    H264_DECODER AAC_DECODER VP9_DECODER OPUS_DECODER AAC_ENCODER \
    H264_PARSER AAC_PARSER VP9_PARSER OPUS_PARSER \
    AAC_ADTSTOASC_BSF EXTRACT_EXTRADATA_BSF SETTS_BSF VP9_SUPERFRAME_BSF ARESAMPLE_FILTER; do
    grep -Fxq "CONFIG_$component" "$evidence/enabled-components.txt" || die "Required FFmpeg component missing: $component"
done
for component in GPL VERSION3 NONFREE NETWORK STATIC AVDEVICE FFPLAY; do
    grep -Fxq "#define CONFIG_$component 0" config.h || die "Expected FFmpeg component to be disabled: $component"
done
grep -Fxq '#define FFMPEG_LICENSE "LGPL version 2.1 or later"' config.h || die 'Unexpected FFmpeg build license.'

run_logged "$evidence/build.log" make -j "$jobs" V=1
run_logged "$evidence/install.log" make install
install -m 0755 -- "$prefix/bin/ffmpeg" "$native_libs/libffmpeg.so"
install -m 0755 -- "$prefix/bin/ffprobe" "$native_libs/libffprobe.so"
for library in "$prefix"/lib/lib*.so; do
    install -m 0755 -- "$library" "$native_libs/"
done
bash "$script_dir/check-elf.sh" "$toolchain/llvm-readelf" "$native_libs" "$evidence/elf" \
    2>&1 | tee "$evidence/elf-check.log"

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
