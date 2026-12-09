#include <jni.h>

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
#if !defined(V8_TARGET_OS_ANDROID) || !defined(V8_TARGET_ARCH_ARM64) || \
    defined(V8_ENABLE_CHECKS)
#error Unexpected V8 target or Release API configuration
#endif

namespace {

constexpr char kSource[] = "new ArrayBuffer(3).byteLength + 39";

// V8 borrows this stack object. Only the backing bytes use the C heap, and
// both allocation and release go through this allocator.
class ProbeAllocator final : public v8::ArrayBuffer::Allocator {
 public:
  void* Allocate(size_t size) override { return std::calloc(1, size); }
  void* AllocateUninitialized(size_t size) override { return std::malloc(size); }
  void Free(void* data, size_t) override { std::free(data); }

  // A deleting destructor is required by the virtual interface. This object
  // must never be handed to an owning V8 API or deleted through the vtable.
  static void operator delete(void*) noexcept { __builtin_trap(); }
};

enum Status : jint { kOk, kBadInput, kInitializationFailed, kEvaluationFailed };

Status CheckFixture(v8::Isolate* isolate, const char* bytes, int length) {
  v8::Isolate::Scope isolate_scope(isolate);
  v8::HandleScope handles(isolate);
  auto context = v8::Context::New(isolate);
  if (context.IsEmpty()) return kInitializationFailed;
  v8::Context::Scope context_scope(context);
  v8::TryCatch caught(isolate);
  v8::Local<v8::String> source;
  v8::Local<v8::Script> script;
  v8::Local<v8::Value> result;
  if (!v8::String::NewFromUtf8(isolate, bytes, v8::NewStringType::kNormal, length)
           .ToLocal(&source) ||
      !v8::Script::Compile(context, source).ToLocal(&script) ||
      !script->Run(context).ToLocal(&result) || !result->IsInt32()) {
    return kEvaluationFailed;
  }
  return result.As<v8::Int32>()->Value() == 42 ? kOk : kEvaluationFailed;
}

}  // namespace

// Compile/link probe only. There is no matching Java class or loader.
extern "C" JNIEXPORT jint JNICALL
Java_me_ditom_downwind_probe_V8LinkProbe_nativeCheck(
    JNIEnv* env, jclass, jbyteArray input) {
  constexpr jsize length = sizeof(kSource) - 1;
  jbyte bytes[length];
  if (input == nullptr || env->GetArrayLength(input) != length) return kBadInput;
  env->GetByteArrayRegion(input, 0, length, bytes);
  if (env->ExceptionCheck() || std::memcmp(bytes, kSource, length) != 0) {
    return kBadInput;
  }

  v8::V8::SetFlagsFromString("--jitless");
  if (!v8::V8::InitializeICU(nullptr)) return kInitializationFailed;
  auto platform = v8::platform::NewDefaultPlatform(1);
  if (!platform) return kInitializationFailed;
  v8::V8::InitializePlatform(platform.get());
  if (!v8::V8::Initialize()) {
    v8::V8::DisposePlatform();
    return kInitializationFailed;
  }

  ProbeAllocator allocator;
  v8::Isolate::CreateParams params;
  params.array_buffer_allocator = &allocator;
  auto* isolate = v8::Isolate::New(params);
  Status status = kInitializationFailed;
  if (isolate != nullptr) {
    status = CheckFixture(isolate, reinterpret_cast<const char*>(bytes), length);
    v8::platform::NotifyIsolateShutdown(platform.get(), isolate);
    isolate->Dispose();
  }
  if (!v8::V8::Dispose()) status = kInitializationFailed;
  v8::V8::DisposePlatform();
  return status;
}
