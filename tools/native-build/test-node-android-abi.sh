#!/usr/bin/env bash
# Cross-link small fixtures only; never execute Android code on the host.
set -euo pipefail
export LC_ALL=C
[[ $# -eq 2 ]] || { echo 'Usage: test-node-android-abi.sh llvm-bin api29-stub-directory' >&2; exit 1; }
bin=$(realpath -e -- "$1")
stubs=$(realpath -e -- "$2")
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd -- "$work"
cat > fixture.cc <<'CPP'
#include <stdio.h>
namespace v8 {
struct V8 { static void InitializePlatform(); static void SetFlagsFromString(); };
void V8::InitializePlatform() {} void V8::SetFlagsFromString() {}
namespace platform { void NewDefaultPlatform() {} }
struct Isolate { static void New(); void TerminateExecution(); };
void Isolate::New() {} void Isolate::TerminateExecution() {}
struct Context { static void New(); }; void Context::New() {}
struct Script { static void Compile(); void Run(); }; void Script::Compile() {}
#ifndef NO_RUN
void Script::Run() {}
#endif
}
extern "C" void anchor() { puts("fixture"); }
#ifdef OPTIONAL
extern "C" {
void ZSTD_trace_compress_begin() __attribute__((weak));
void ZSTD_trace_compress_end() __attribute__((weak));
void ZSTD_trace_decompress_begin() __attribute__((weak));
void ZSTD_trace_decompress_end() __attribute__((weak));
}
extern "C" void traces() {
 if (ZSTD_trace_compress_begin) ZSTD_trace_compress_begin();
 if (ZSTD_trace_compress_end) ZSTD_trace_compress_end();
 if (ZSTD_trace_decompress_begin) ZSTD_trace_decompress_begin();
 if (ZSTD_trace_decompress_end) ZSTD_trace_decompress_end();
}
#endif
#ifdef UNKNOWN_WEAK
extern "C" void unknown_weak() __attribute__((weak));
extern "C" void unknown() { if (unknown_weak) unknown_weak(); }
#endif
#ifdef KNOWN_STRONG
extern "C" void ZSTD_trace_compress_begin();
extern "C" void strong() { ZSTD_trace_compress_begin(); }
#endif
#ifdef UNKNOWN_STRONG
extern "C" void unknown_strong();
extern "C" void strong() { unknown_strong(); }
#endif
#ifdef VERSIONED
extern "C" int memfd_create(const char*, unsigned int) __attribute__((weak));
extern "C" int versioned() { return memfd_create ? memfd_create("test",0) : -1; }
#endif
CPP
cat > tls-def.cc <<'CPP'
namespace v8::internal::trap_handler { thread_local int g_thread_in_wasm_code; }
CPP
cat > tls-use.cc <<'CPP'
namespace v8::internal::trap_handler { extern thread_local int g_thread_in_wasm_code; }
extern "C" __attribute__((visibility("default"))) int* address(){return &v8::internal::trap_handler::g_thread_in_wasm_code;}
CPP
cxx="$bin/aarch64-linux-android29-clang++"
runtime=$("$cxx" --print-libgcc-file-name)
"$bin/llvm-ar" x "$runtime" aarch64.c.o
compile=("$cxx" -shared -fPIC -nostdlib++)
"${compile[@]}" fixture.cc -o clean.so
"${compile[@]}" -DOPTIONAL fixture.cc tls-use.cc tls-def.cc aarch64.c.o -Wl,--no-undefined -o optional.so
"${compile[@]}" -DUNKNOWN_WEAK fixture.cc -o unknown-weak.so
"${compile[@]}" -DKNOWN_STRONG fixture.cc -o known-strong.so
"${compile[@]}" -DUNKNOWN_STRONG fixture.cc -o unknown-strong.so
"${compile[@]}" -DNO_RUN fixture.cc -o no-run.so
"$bin/aarch64-linux-android30-clang++" -shared -fPIC -nostdlib++ -DVERSIONED fixture.cc -o versioned.so
for entry in clean optional unknown-weak known-strong unknown-strong no-run versioned; do
    if bash "$script_dir/check-node-android-abi.sh" "$bin" "$stubs" "$entry.so" "evidence-$entry" > "$entry.log" 2>&1; then
        result=pass
    else
        result=reject
    fi
    printf '%s: %s\n' "$entry" "$result"
    cat -- "$entry.log"
    case "$entry:$result" in
        clean:pass|optional:pass|unknown-weak:reject|known-strong:reject|unknown-strong:reject|no-run:reject|versioned:reject) ;;
        *) exit 1;;
    esac
done
cmp evidence-optional/approved-optional-weak.txt evidence-optional/optional-weak-imports.txt
[[ ! -s evidence-optional/unresolved-symbols.txt ]]
grep -Fxq ZSTD_trace_compress_begin evidence-known-strong/unresolved-symbols.txt
grep -Fxq unknown_weak evidence-unknown-weak/unresolved-symbols.txt
grep -Fxq unknown_strong evidence-unknown-strong/unresolved-symbols.txt
grep -Fxq memfd_create@LIBC_R evidence-versioned/unresolved-symbols.txt
grep -Fq 'Expected V8 entry is absent: v8::Script::Run(' no-run.log
printf 'Node Android ABI preflight passed all seven cases.\n'
