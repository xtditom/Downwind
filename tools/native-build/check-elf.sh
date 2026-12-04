#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

die() { printf 'ELF check failed: %s\n' "$*" >&2; exit 1; }

[[ $# -eq 3 || $# -eq 4 ]] || die 'Usage: bash check-elf.sh llvm-readelf native-lib-directory evidence-directory [ffmpeg|quickjs|openssl|quickjs-evaluator|node-android]'
readelf=$1
lib_dir=$2
evidence=$3
component=${4:-ffmpeg}
mkdir -p -- "$evidence"

case $component in
    ffmpeg) required_files=(libffmpeg.so libffprobe.so libavutil.so libavcodec.so libavformat.so);;
    quickjs) required_files=(libqjs.so);;
    quickjs-evaluator) required_files=(libdownwind_quickjs.so);;
    node-android) required_files=(libnode.so);;
    openssl) required_files=(libcrypto_python.so libssl_python.so ossl-modules/legacy.so
        engines-3/afalg.so engines-3/capi.so engines-3/loader_attic.so engines-3/padlock.so);;
    *) die "Unknown component: $component";;
esac
for required in "${required_files[@]}"; do
    [[ -f $lib_dir/$required ]] || die "Missing $required"
done

graph="$evidence/needed.txt"
: > "$graph"
if [[ $component == openssl || $component == quickjs-evaluator || $component == node-android ]]; then
    # Inspect the whole native tree so versioned aliases cannot evade the allowlist.
    mapfile -d '' -t elf_files < <(find "$lib_dir" -mindepth 1 ! -type d -print0 | sort -z)
else
    elf_files=("$lib_dir"/*.so)
fi
for elf in "${elf_files[@]}"; do
    name=${elf##*/}
    [[ -f $elf && ! -L $elf ]] || die "Expected a regular file for $name"
    case $component in
        quickjs) [[ $name == libqjs.so ]] || die "Unexpected QuickJS native file: $name";;
        quickjs-evaluator) [[ $elf == "$lib_dir/libdownwind_quickjs.so" ]] || die "Unexpected evaluator native file: $elf";;
        node-android) [[ $elf == "$lib_dir/libnode.so" ]] || die "Unexpected Node native file: $elf";;
        openssl)
            case ${elf#"$lib_dir/"} in
                libcrypto_python.so|libssl_python.so|ossl-modules/legacy.so|engines-3/afalg.so|engines-3/capi.so|engines-3/loader_attic.so|engines-3/padlock.so) ;;
                *) die "Unexpected OpenSSL native file: $elf";;
            esac
            ;;
    esac
    report="$evidence/$name.txt"
    "$readelf" --wide --file-header --program-headers --dynamic-table --notes "$elf" > "$report"
    grep -Eq 'Class:[[:space:]]+ELF64([[:space:]]|$)' "$report" || die "$name is not ELF64"
    grep -Eq 'Machine:[[:space:]]+AArch64([[:space:]]|$)' "$report" || die "$name is not AArch64"
    grep -Eq 'Type:[[:space:]]+DYN([[:space:]]|$)' "$report" || die "$name is neither PIE nor a shared object"
    if [[ $component == ffmpeg ]]; then
        grep -Eq '\(RUNPATH\).*\[\$\{ORIGIN\}\]' "$report" || die "$name lacks the required relative RUNPATH"
    elif grep -Eq '\(RUNPATH\)' "$report"; then
        die "$name contains an unexpected RUNPATH"
    fi
    if grep -Eq '\((RPATH|TEXTREL)\)|\(FLAGS\).*TEXTREL|^[[:space:]]*GNU_STACK[[:space:]].*R[[:space:]]*W[[:space:]]*E' "$report"; then
        die "$name contains RPATH, text relocations or an executable stack"
    fi

    loads=0
    while read -r offset vaddr alignment flags; do
        for value in "$offset" "$vaddr" "$alignment"; do
            [[ $value =~ ^0x[0-9a-fA-F]+$ ]] || die "Unrecognized LOAD entry in $name"
        done
        (( alignment >= 0x4000 && (vaddr - offset) % 0x4000 == 0 )) || die "$name has a LOAD segment incompatible with 16 KB pages"
        [[ $flags != *W*E* ]] || die "$name has a writable, executable LOAD segment"
        loads=$((loads + 1))
    done < <(awk '$1 == "LOAD" { flags=""; for (i=7;i<NF;i++) flags=flags $i; print $2,$3,$NF,flags }' "$report")
    (( loads > 0 )) || die "$name has no LOAD segments"

    needed=$(sed -nE 's/.*\(NEEDED\).*\[([^]]+)\].*/\1/p' "$report")
    [[ -n $needed ]] || die "$name has no recorded shared dependencies"
    case "$component:$name" in
        ffmpeg:libffmpeg.so|ffmpeg:libffprobe.so|quickjs:libqjs.so)
            grep -Fq '[Requesting program interpreter: /system/bin/linker64]' "$report" || die "$name has the wrong interpreter"
            grep -Eq '\(FLAGS_1\).*\bPIE\b' "$report" || die "$name lacks the PIE flag"
            [[ -x $elf ]] || die "$name is missing its executable file mode"
            if [[ $component == ffmpeg ]]; then
                for shared in libavcodec.so libavformat.so libavutil.so; do
                    grep -Fxq "$shared" <<< "$needed" || die "$name does not link to $shared"
                done
            else
                grep -Eq '^[[:space:]]*GNU_STACK[[:space:]].*[[:space:]]R[[:space:]]*W[[:space:]]+0x[0-9a-fA-F]+[[:space:]]*$' "$report" \
                    || die "$name lacks a non-executable GNU_STACK"
                grep -Eq '^[[:space:]]*GNU_RELRO[[:space:]]' "$report" || die "$name lacks GNU_RELRO"
                grep -Eq '\(FLAGS(_1)?\).*\b(BIND_NOW|NOW)\b|\(BIND_NOW\)' "$report" || die "$name lacks immediate binding"
                grep -Fxq 'libc.so' <<< "$needed" || die "$name does not link to Android libc"
            fi
            ;;
        *)
            if grep -Eq 'Requesting program interpreter|\(FLAGS_1\).*\bPIE\b' "$report"; then
                die "$name is an executable, expected a shared library"
            fi
            soname=$(sed -nE 's/.*\(SONAME\).*\[([^]]+)\].*/\1/p' "$report")
            if [[ $component == openssl && $elf != "$lib_dir/$name" ]]; then
                [[ -z $soname || $soname == "$name" ]] || die "$name has incompatible module SONAME: $soname"
            else
                [[ $soname == "$name" ]] || die "$name has incompatible SONAME: $soname"
            fi
            if [[ $component == openssl || $component == quickjs-evaluator || $component == node-android ]]; then
                grep -Eq '^[[:space:]]*GNU_STACK[[:space:]].*[[:space:]]R[[:space:]]*W[[:space:]]+0x[0-9a-fA-F]+[[:space:]]*$' "$report" \
                    || die "$name lacks a non-executable GNU_STACK"
                grep -Eq '^[[:space:]]*GNU_RELRO[[:space:]]' "$report" || die "$name lacks GNU_RELRO"
                grep -Eq '\(FLAGS_1\).*\bNOW\b' "$report" || die "$name lacks immediate binding"
                grep -Fxq 'libc.so' <<< "$needed" || die "$name does not link to Android libc"
                if [[ $component == openssl ]]; then
                    grep -Eq '\(FLAGS_1\).*\bNODELETE\b' "$report" || die "$name lacks NODELETE"
                    if [[ $name != libcrypto_python.so ]]; then
                        grep -Fxq 'libcrypto_python.so' <<< "$needed" || die "$name does not link to libcrypto_python.so"
                    fi
                fi
            fi
            ;;
    esac

    printf '%s\n' "$name" >> "$graph"
    while IFS= read -r library; do
        if [[ $component == node-android ]]; then
            case $library in
                libc.so|libdl.so|libm.so|liblog.so) ;;
                *) die "$name requires unexpected library $library";;
            esac
        fi
        if [[ $component == quickjs || $component == openssl || $component == quickjs-evaluator ]]; then
            case $library in
                libc.so|libdl.so|libm.so) ;;
                libcrypto_python.so)
                    [[ $component == openssl && $name != libcrypto_python.so ]] || die "$name requires unexpected library $library"
                    ;;
                *) die "$name requires unexpected library $library";;
            esac
        fi
        case $library in
            libc.so|libdl.so|libm.so|liblog.so|libz.so) location='Android API 29';;
            libcrypto_python.so)
                [[ $component == openssl && -f $lib_dir/$library ]] || die "$name requires unexpected library $library"
                location='artifact'
                ;;
            libavcodec.so|libavfilter.so|libavformat.so|libavutil.so|libswresample.so|libswscale.so)
                [[ -f $lib_dir/$library ]] || die "$name requires missing peer $library"
                location='artifact'
                ;;
            *) die "$name requires unexpected library $library";;
        esac
        printf '  %s (%s)\n' "$library" "$location" >> "$graph"
    done <<< "$needed"
done
printf 'ELF checks passed. Dependency graph: %s\n' "$graph"
