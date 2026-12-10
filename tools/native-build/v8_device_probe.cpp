#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <sys/resource.h>
#include <time.h>

#include <atomic>
#include <cstdlib>
#include <cstring>
#include <memory>

#include "libplatform/libplatform.h"
#include "v8.h"
#include "v8-version.h"

static_assert(__ANDROID_API__ == 29 && sizeof(void*) == 8);
static_assert(V8_MAJOR_VERSION == 13 && V8_MINOR_VERSION == 6 &&
              V8_BUILD_NUMBER == 233 && V8_PATCH_LEVEL == 17);
static_assert(_LIBCPP_ABI_VERSION == 1);
static_assert(!v8::internal::PointerCompressionIsEnabled());
static_assert(!v8::internal::SmiValuesAre31Bits());
static_assert(!v8::internal::SandboxIsEnabled());
#if !defined(V8_TARGET_OS_ANDROID) || !defined(V8_TARGET_ARCH_ARM64) || defined(V8_ENABLE_CHECKS)
#error Unexpected V8 target or Release API configuration
#endif

namespace {

constexpr size_t kMiB = 1024 * 1024;
constexpr size_t kExternalLimit = 8 * kMiB;
constexpr size_t kResultLimit = 256 * 1024;
constexpr size_t kStackLimit = 512 * 1024;
constexpr char kTag[] = "DownwindV8";
constexpr char kSource[] = "new ArrayBuffer(3).byteLength + 39";
constexpr char kChecks[] =
    "typeof require === 'undefined' && typeof process === 'undefined' && "
    "typeof Buffer === 'undefined' && typeof WebAssembly === 'undefined' && "
    "new Intl.NumberFormat('de-DE').format(1234.5) === '1.234,5'";

class ProbeAllocator final : public v8::ArrayBuffer::Allocator {
 public:
  void* Allocate(size_t size) override { return AllocateBytes(size, true); }
  void* AllocateUninitialized(size_t size) override { return AllocateBytes(size, false); }

  void Free(void* data, size_t size) override {
    std::free(data);
    if (outstanding_.fetch_sub(size) < size) std::abort();
    released_ += size;
  }

  bool Complete() const { return outstanding_ == 0 && allocated_ == released_; }
  size_t allocated() const { return allocated_; }
  size_t released() const { return released_; }
  size_t peak() const { return peak_; }
  size_t denied() const { return denied_; }
  static void operator delete(void*) noexcept { __builtin_trap(); }

 private:
  void* AllocateBytes(size_t size, bool zero) {
    size_t current = outstanding_;
    do {
      if (size > kExternalLimit - current) {
        ++denied_;
        return nullptr;
      }
    } while (!outstanding_.compare_exchange_weak(current, current + size));
    void* data = zero ? std::calloc(1, size) : std::malloc(size);
    if (data == nullptr) outstanding_ -= size;
    else {
      allocated_ += size;
      size_t peak = peak_;
      while (peak < current + size && !peak_.compare_exchange_weak(peak, current + size)) {}
    }
    return data;
  }

  std::atomic<size_t> outstanding_{0};
  std::atomic<size_t> allocated_{0};
  std::atomic<size_t> released_{0};
  std::atomic<size_t> peak_{0};
  std::atomic<size_t> denied_{0};
};

void Stage(const char* stage) { __android_log_write(ANDROID_LOG_INFO, kTag, stage); }

// Status byte values match EvaluatorProtocol.Status.
enum Status : jbyte { kOk, kEvalError, kOutputLimit, kInterrupted, kNoOutput, kBadInput,
                      kLoadError = 12, kTeardownError = 13 };

struct Result {
  ~Result() { std::free(bytes); }
  char* bytes = nullptr;
  size_t length = 0;
  Status status = kNoOutput;
};

void LogResult(const v8::FunctionCallbackInfo<v8::Value>& args) {
  auto* result = static_cast<Result*>(args.Data().As<v8::External>()->Value());
  if (result->status == kOutputLimit) return;
  if (result->status != kNoOutput || args.Length() != 1 || !args[0]->IsString()) {
    result->status = kEvalError;
    return;
  }
  auto text = args[0].As<v8::String>();
  result->length = text->Utf8LengthV2(args.GetIsolate());
  if (result->length > kResultLimit) {
    result->status = kOutputLimit;
    return;
  }
  if (result->length == 0) {
    result->status = kEvalError;
    return;
  }
  result->bytes = static_cast<char*>(std::malloc(result->length));
  if (result->bytes == nullptr || text->WriteUtf8V2(args.GetIsolate(), result->bytes, result->length,
          v8::String::WriteFlags::kReplaceInvalidUtf8) != result->length) {
    result->status = kEvalError;
    return;
  }
  result->status = kOk;
}

void CountGeneratedCode(const v8::JitCodeEvent* event) {
  if (event->type == v8::JitCodeEvent::CODE_ADDED && event->code_type != v8::JitCodeEvent::BYTE_CODE) {
    ++*static_cast<unsigned*>(event->isolate->GetData(0));
  }
}

long long Millis(clockid_t clock) {
  timespec now{};
  if (clock_gettime(clock, &now) != 0) std::abort();
  return now.tv_sec * 1000ll + now.tv_nsec / 1000000;
}

uintptr_t VerifiedStackLimit() {
  pthread_attr_t attributes;
  if (pthread_getattr_np(pthread_self(), &attributes) != 0) return 0;
  void* base = nullptr;
  size_t size = 0;
  const int status = pthread_attr_getstack(&attributes, &base, &size);
  pthread_attr_destroy(&attributes);
  const auto address = reinterpret_cast<uintptr_t>(__builtin_frame_address(0));
  const auto start = reinterpret_cast<uintptr_t>(base);
  // Leave ample room on the native stack below the JS trap.
  if (status != 0 || address >= start + size || address <= start + kStackLimit + 64 * 1024) return 0;
  return address - kStackLimit;
}

bool Evaluate(v8::Isolate* isolate, v8::Local<v8::Context> context,
              const char* bytes, int length, v8::Local<v8::Value>* result) {
  v8::Local<v8::String> source;
  v8::Local<v8::Script> script;
  return v8::String::NewFromUtf8(isolate, bytes, v8::NewStringType::kNormal, length).ToLocal(&source) &&
         v8::Script::Compile(context, source).ToLocal(&script) && script->Run(context).ToLocal(result);
}

void RunFixture(v8::Isolate* isolate, const char* bytes, int length, bool startup, Result* result,
                long long initialized_at) {
  v8::Isolate::Scope isolate_scope(isolate);
  v8::HandleScope handles(isolate);
  auto context = v8::Context::New(isolate);
  result->status = kLoadError;
  if (context.IsEmpty()) return;
  v8::Context::Scope context_scope(context);
  v8::TryCatch caught(isolate);
  v8::Local<v8::Value> value;
  if (!Evaluate(isolate, context, kChecks, sizeof(kChecks) - 1, &value) || !value->IsTrue()) return;
  v8::Local<v8::Function> log;
  auto console = v8::Object::New(isolate);
  if (!v8::Function::New(context, LogResult, v8::External::New(isolate, result)).ToLocal(&log) ||
      !console->CreateDataProperty(context, v8::String::NewFromUtf8Literal(isolate, "log"), log).FromMaybe(false) ||
      !context->Global()->CreateDataProperty(context, v8::String::NewFromUtf8Literal(isolate, "console"), console)
           .FromMaybe(false)) return;

  unsigned code_count = 0;
  isolate->SetData(0, &code_count);
  isolate->SetJitCodeEventHandler(v8::kJitCodeEventDefault, CountGeneratedCode);
  result->status = kNoOutput;
  const auto started = Millis(CLOCK_MONOTONIC);
  const auto cpu = Millis(CLOCK_THREAD_CPUTIME_ID);
  Stage("fixture_eval_start");
  const bool evaluated = Evaluate(isolate, context, bytes, length, &value);
  const auto cpu_ms = Millis(CLOCK_THREAD_CPUTIME_ID) - cpu;
  const auto wall_ms = Millis(CLOCK_MONOTONIC) - started;
  isolate->SetJitCodeEventHandler(v8::kJitCodeEventDefault, nullptr);
  isolate->SetData(0, nullptr);
  __android_log_print(ANDROID_LOG_INFO, kTag, "init_ms=%lld eval_cpu_ms=%lld eval_wall_ms=%lld machine_code_events=%u",
                      started - initialized_at, cpu_ms, wall_ms, code_count);
  if (!evaluated || code_count != 0) result->status = kEvalError;
  else if (startup) {
    if (!value->IsInt32() || value.As<v8::Int32>()->Value() != 42) {
      result->status = kEvalError;
      return;
    }
    constexpr char expected[] = "{\"answer\":42}";
    result->length = sizeof(expected) - 1;
    result->bytes = static_cast<char*>(std::malloc(result->length));
    if (!result->bytes) {
      result->status = kEvalError;
      return;
    }
    std::memcpy(result->bytes, expected, result->length);
    result->status = kOk;
  }
}

void RunJob(const char* bytes, int length, bool startup, bool bounded, Result* result) {
  result->status = kLoadError;
  rlimit cpu{};
  const rlim_t cpu_limit = bounded ? 8 : 5;
  if (getrlimit(RLIMIT_CPU, &cpu) != 0 || cpu.rlim_cur != cpu_limit || cpu.rlim_max != cpu_limit) return;
  const auto initialized_at = Millis(CLOCK_MONOTONIC);
  Stage("initialize_icu");
  v8::V8::SetFlagsFromString("--jitless --no-expose-wasm");
  if (!v8::V8::InitializeICU(nullptr)) return;
  auto platform = v8::platform::NewDefaultPlatform(1);
  if (!platform) return;
  v8::V8::InitializePlatform(platform.get());
  Stage("initialize_v8");
  if (!v8::V8::Initialize()) {
    v8::V8::DisposePlatform();
    return;
  }
  __android_log_print(ANDROID_LOG_INFO, kTag, "v8_ready version=%s", v8::V8::GetVersion());

  ProbeAllocator allocator;
  v8::Isolate::CreateParams params;
  params.array_buffer_allocator = &allocator;
  params.constraints.set_max_old_generation_size_in_bytes((bounded ? 192 : 64) * kMiB);
  params.constraints.set_max_young_generation_size_in_bytes((bounded ? 32 : 16) * kMiB);
  const auto stack = VerifiedStackLimit();
  params.constraints.set_stack_limit(reinterpret_cast<uint32_t*>(stack));
  __android_log_print(ANDROID_LOG_INFO, kTag, "cpu_limit=%llu stack_bytes=%zu",
                      static_cast<unsigned long long>(cpu.rlim_cur), stack ? kStackLimit : 0);
  auto* isolate = stack ? v8::Isolate::New(params) : nullptr;
  if (isolate != nullptr) {
    v8::HeapStatistics heap;
    isolate->GetHeapStatistics(&heap);
    // V8 reports three semi-spaces after rounding the configured young generation.
    const size_t heap_limit = (bounded ? 240 : 88) * kMiB;
    if (bounded) {
      __android_log_print(ANDROID_LOG_INFO, kTag, "bounded_heap_limit=%zu", heap.heap_size_limit());
    }
    if (heap.heap_size_limit() == heap_limit) RunFixture(isolate, bytes, length, startup, result, initialized_at);
    isolate->GetHeapStatistics(&heap);
    __android_log_print(ANDROID_LOG_INFO, kTag, "heap_limit=%zu heap_used=%zu external=%zu",
                        heap.heap_size_limit(), heap.used_heap_size(), heap.external_memory());
    Stage("isolate_dispose");
    v8::platform::NotifyIsolateShutdown(platform.get(), isolate);
    isolate->Dispose();
  }
  const bool disposed = v8::V8::Dispose();
  v8::V8::DisposePlatform();
  platform.reset();
  __android_log_print(ANDROID_LOG_INFO, kTag, "cleanup allocated=%zu released=%zu peak=%zu denied=%zu",
                      allocator.allocated(), allocator.released(), allocator.peak(), allocator.denied());
  if (!disposed || !allocator.Complete() || (startup && result->status == kOk && allocator.allocated() != 3)) {
    result->status = kTeardownError;
  }
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_me_ditom_downwind_probe_V8DeviceProbe_nativeEvaluate(
    JNIEnv* env, jclass, jbyteArray input, jboolean startup, jboolean bounded) {
  Result result;
  result.status = kBadInput;
  const jsize length = input ? env->GetArrayLength(input) : 0;
  if (length > 0 && length <= 8 * static_cast<jsize>(kMiB)) {
    jbyte* bytes = env->GetByteArrayElements(input, nullptr);
    if (bytes == nullptr) return nullptr;
    if (!startup || (length == sizeof(kSource) - 1 && std::memcmp(bytes, kSource, length) == 0)) {
      RunJob(reinterpret_cast<const char*>(bytes), length, startup, bounded, &result);
    }
    env->ReleaseByteArrayElements(input, bytes, JNI_ABORT);
  }
  const auto size = result.status == kOk ? static_cast<jsize>(result.length) : 0;
  jbyteArray frame = env->NewByteArray(size + 1);
  if (frame != nullptr) {
    const jbyte status = result.status;
    env->SetByteArrayRegion(frame, 0, 1, &status);
    if (size > 0) env->SetByteArrayRegion(frame, 1, size, reinterpret_cast<const jbyte*>(result.bytes));
  }
  return frame;
}
