#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

die() { printf 'Node Android ABI check failed: %s\n' "$*" >&2; exit 1; }
[[ $# -eq 4 ]] || die 'Usage: check-node-android-abi.sh llvm-bin api-stub-directory libnode.so evidence-directory'
bin=$1
stubs=$2
library=$3
evidence=$4
mkdir -p -- "$evidence"

needed=$("$bin/llvm-readelf" --dynamic-table "$library" | sed -nE 's/.*\(NEEDED\).*\[([^]]+)\].*/\1/p')
[[ -n $needed ]] || die 'Missing DT_NEEDED entries.'
for dependency in $needed; do
    case $dependency in
        libc.so|libdl.so|libm.so|liblog.so) ;;
        *) die "Unexpected native dependency: $dependency";;
    esac
    [[ -f $stubs/$dependency ]] || die "Missing Android API 29 stub: $dependency"
done

# Preserve symbol versions. A default export also resolves an unversioned import.
"$bin/llvm-readelf" --wide --dyn-syms "$library" |
    awk '$7=="UND" && ($5=="GLOBAL" || $5=="WEAK") && NF >= 8 { print $5 "\t" $8 }' |
    sort -u > "$evidence/import-bindings.txt"
cut -f2 "$evidence/import-bindings.txt" | sort -u > "$evidence/imports.txt"
[[ -s $evidence/imports.txt ]] || die 'No dynamic imports found.'
{
    for dependency in $needed; do
        "$bin/llvm-readelf" --wide --dyn-syms "$stubs/$dependency"
    done
} | awk '$7!="UND" && ($5=="GLOBAL" || $5=="WEAK") && ($6=="DEFAULT" || $6=="PROTECTED") && NF >= 8 {
        name=$8
        if (name ~ /@@/) {
            sub(/@@.*/, "", name); print name
            name=$8; sub(/@@/, "@", name)
        }
        print name
    }' | sort -u > "$evidence/api29-exports.txt"
comm -23 "$evidence/imports.txt" "$evidence/api29-exports.txt" > "$evidence/missing-imports.txt"

# Exact, unversioned optional references reviewed for Node 24.23.0 and 24.24.0 / NDK r28c.
# Zstd trace hooks are weak and null-checked; the V8 TLS initializer is
# optional for zero-initialized TLS; compiler-rt tests memfd_create's address.
# Re-review on pin changes. Never exempt a strong or unknown missing import.
printf '%s\n' \
    ZSTD_trace_compress_begin ZSTD_trace_compress_end \
    ZSTD_trace_decompress_begin ZSTD_trace_decompress_end \
    _ZTHN2v88internal12trap_handler21g_thread_in_wasm_codeE \
    memfd_create | sort -u > "$evidence/approved-optional-weak.txt"
awk '$1=="WEAK" {print $2}' "$evidence/import-bindings.txt" | sort -u > "$evidence/weak-imports.txt"
awk '$1=="GLOBAL" {print $2}' "$evidence/import-bindings.txt" | sort -u > "$evidence/strong-imports.txt"
comm -12 "$evidence/missing-imports.txt" "$evidence/approved-optional-weak.txt" |
    comm -12 - "$evidence/weak-imports.txt" |
    comm -23 - "$evidence/strong-imports.txt" > "$evidence/optional-weak-imports.txt"
comm -23 "$evidence/missing-imports.txt" "$evidence/optional-weak-imports.txt" > "$evidence/unresolved-symbols.txt"
if [[ -s $evidence/optional-weak-imports.txt ]]; then
    printf 'Reviewed optional weak imports absent from API 29:\n'
    cat -- "$evidence/optional-weak-imports.txt"
fi
if [[ -s $evidence/unresolved-symbols.txt ]]; then
    cat -- "$evidence/unresolved-symbols.txt" >&2
    die 'Imports missing from the direct Android API 29 dependency stubs.'
fi

"$bin/llvm-nm" --dynamic --defined-only --demangle --format=posix "$library" > "$evidence/exports.txt"
for entry in 'v8::V8::InitializePlatform(' 'v8::V8::SetFlagsFromString(' 'v8::platform::NewDefaultPlatform(' \
    'v8::Isolate::New(' 'v8::Isolate::TerminateExecution(' 'v8::Context::New(' 'v8::Script::Compile(' 'v8::Script::Run('; do
    grep -Fq "$entry" "$evidence/exports.txt" || die "Expected V8 entry is absent: $entry"
    printf '%s\n' "$entry"
done
printf 'All required dynamic imports resolve against the Android API 29 link stubs; only reviewed optional weak imports may be absent. Required V8 exports are present.\n'
