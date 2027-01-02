#include <jni.h>
#ifdef RW_LIBROCKET
#include <Rocket/Core.h>
#include <Rocket/Core/ElementText.h>
#include <Rocket/Core/ElementUtilities.h>
#include <Rocket/Controls.h>
#include <Rocket/Controls/ElementFormControl.h>
#include <set>
namespace Rml = Rocket::Core;
using FormControl = Rocket::Controls::ElementFormControl;
#else
#include <RmlUi/Core.h>
#include <RmlUi/Core/Elements/ElementFormControl.h>
using FormControl = Rml::ElementFormControl;
#endif
#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <thread>
#include <type_traits>
#include <unordered_map>
#include <vector>

#if defined(_WIN32) && !defined(_WIN64) && (defined(_M_IX86) || defined(__i386__))
// x86 JVM 由被调方清栈，误用省略 __stdcall 的头文件会在首次 JNI 调用时破坏调用栈。
static_assert(std::is_same_v<void (JNICALL *)(), void (__stdcall *)()>,
    "Windows x86 JNI requires __stdcall. Set -PnativeJdkHome to a 32-bit JDK 17.");
#endif

namespace {
void fail(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type) { env->ThrowNew(type, message); env->DeleteLocalRef(type); }
}

// JNI modified UTF-8 不适用于 RML；显式合并代理对并保留嵌入 NUL。
Rml::String utf8(JNIEnv* env, jstring value) {
    if (!value) throw std::invalid_argument("Null text");
    const jsize size = env->GetStringLength(value);
    std::vector<jchar> chars(static_cast<size_t>(size));
    if (size) env->GetStringRegion(value, 0, size, chars.data());
    if (env->ExceptionCheck()) return {};
    Rml::String result;
    for (jsize i = 0; i < size; ++i) {
        unsigned cp = chars[i];
        if (cp >= 0xd800 && cp <= 0xdbff) {
            if (i + 1 < size && chars[i + 1] >= 0xdc00 && chars[i + 1] <= 0xdfff)
                cp = 0x10000 + ((cp - 0xd800) << 10) + (chars[++i] - 0xdc00);
            else cp = 0xfffd;
        } else if (cp >= 0xdc00 && cp <= 0xdfff) cp = 0xfffd;
        if (cp < 0x80) result += static_cast<char>(cp);
        else if (cp < 0x800) {
            result += static_cast<char>(0xc0 | (cp >> 6));
            result += static_cast<char>(0x80 | (cp & 63));
        } else if (cp < 0x10000) {
            result += static_cast<char>(0xe0 | (cp >> 12));
            result += static_cast<char>(0x80 | ((cp >> 6) & 63));
            result += static_cast<char>(0x80 | (cp & 63));
        } else {
            result += static_cast<char>(0xf0 | (cp >> 18));
            result += static_cast<char>(0x80 | ((cp >> 12) & 63));
            result += static_cast<char>(0x80 | ((cp >> 6) & 63));
            result += static_cast<char>(0x80 | (cp & 63));
        }
    }
    return result;
}

jstring javaString(JNIEnv* env, const Rml::String& text) {
#ifdef RW_LIBROCKET
    const size_t length = text.Length();
#else
    const size_t length = text.size();
#endif
    std::vector<jchar> chars;
    for (size_t i = 0; i < length;) {
        unsigned cp = static_cast<unsigned char>(text[i++]);
        unsigned count = 0, minimum = 0;
        if (cp >= 0xc2 && cp <= 0xdf) { cp &= 31; count = 1; minimum = 0x80; }
        else if (cp >= 0xe0 && cp <= 0xef) { cp &= 15; count = 2; minimum = 0x800; }
        else if (cp >= 0xf0 && cp <= 0xf4) { cp &= 7; count = 3; minimum = 0x10000; }
        else if (cp >= 0x80) cp = 0xfffd;
        bool valid = true;
        for (unsigned n = 0; n < count; ++n) {
            if (i >= length || (static_cast<unsigned char>(text[i]) & 0xc0) != 0x80) { valid = false; break; }
            cp = (cp << 6) | (static_cast<unsigned char>(text[i++]) & 63);
        }
        if (!valid || cp < minimum || cp > 0x10ffff || (cp >= 0xd800 && cp <= 0xdfff)) cp = 0xfffd;
        if (cp >= 0x10000) { cp -= 0x10000; chars.push_back(static_cast<jchar>(0xd800 + (cp >> 10))); chars.push_back(static_cast<jchar>(0xdc00 + (cp & 1023))); }
        else chars.push_back(static_cast<jchar>(cp));
    }
    return env->NewString(chars.data(), static_cast<jsize>(chars.size()));
}

// 两个库的文档和图形接口版本不同。JNI 引用、线程边界、文件访问和像素格式共用一份实现。
struct Bridge : Rml::RenderInterface, Rml::SystemInterface, Rml::FileInterface {
    JavaVM* vm = nullptr;
    jobject callbacks = nullptr;
    jthrowable pending = nullptr; // 仅在当前 JNI 调用期间存活，返回前必须交回 JVM。
    std::thread::id owner = std::this_thread::get_id();
    bool initialized = false, failed = false, closing = false;
    Rml::Context* context = nullptr;
    Rml::ElementDocument* document = nullptr;
    std::vector<Rml::byte> font;
    std::array<bool, 256> pressed{};
    int locks = 0;
    const std::chrono::steady_clock::time_point start = std::chrono::steady_clock::now();
    jmethodID compile, render, releaseGeometry, generate, loadTexture, releaseTexture,
        enableScissor, scissor, transform, readFile, action, log, keyboard;
    struct File { std::vector<jbyte> data; size_t position = 0; };
    std::unordered_map<Rml::FileHandle, File> files;
    Rml::FileHandle nextFile = 1;
    struct ScriptListener final : Rml::EventListener {
        Bridge& session;
        Rml::String script;
        ScriptListener(Bridge& session, const Rml::String& script) : session(session), script(script) {}
        void ProcessEvent(Rml::Event&) override { session.dispatch("script:" + script); }
        void OnDetach(Rml::Element*) override { delete this; }
    };
    struct ScriptInstancer final : Rml::EventListenerInstancer {
        Bridge& session;
        explicit ScriptInstancer(Bridge& session) : session(session) {}
        Rml::EventListener* InstanceEventListener(const Rml::String& script, Rml::Element*) override {
            return new ScriptListener(session, script);
        }
#ifdef RW_LIBROCKET
        // Factory 和所在会话共同持有 instancer，最后的引用随会话释放。
        void Release() override {}
#endif
    } scriptInstancer{*this};
    void dispatch(const Rml::String& value) {
        jstring text = javaString(env(), value);
        if (!capture()) call(action, text);
        if (text) env()->DeleteLocalRef(text);
    }
    JNIEnv* env() const {
        JNIEnv* result = nullptr;
        if (vm) vm->GetEnv(reinterpret_cast<void**>(&result), JNI_VERSION_1_6);
        return result;
    }
    bool capture() {
        JNIEnv* e = env();
        if (!e->ExceptionCheck()) return false;
        jthrowable error = e->ExceptionOccurred();
        e->ExceptionClear();
        if (!pending) pending = error; else e->DeleteLocalRef(error);
        failed = true;
        return true;
    }
    void raise() {
        if (pending) { JNIEnv* e = env(); e->Throw(pending); e->DeleteLocalRef(pending); pending = nullptr; }
    }
    bool allowed() const { return callbacks && (!failed || closing); }
    template<class... Args> void call(jmethodID method, Args... args) {
        if (!allowed()) return;
        env()->CallVoidMethod(callbacks, method, args...);
        capture();
    }
    template<class... Args> jlong callLong(jmethodID method, Args... args) {
        if (!allowed()) return 0;
        jlong result = env()->CallLongMethod(callbacks, method, args...);
        return capture() ? 0 : result;
    }
    jmethodID method(JNIEnv* e, jclass type, const char* name, const char* signature) {
        jmethodID result = e->GetMethodID(type, name, signature);
        if (!result) throw std::runtime_error("RmlCallbacks method lookup failed");
        return result;
    }
    void initialize(JNIEnv* e, jobject cb, jbyteArray bytes) {
        if (!cb || !bytes) throw std::invalid_argument("Callbacks and font are required");
        if (e->GetJavaVM(&vm) != JNI_OK) throw std::runtime_error("GetJavaVM failed");
        callbacks = e->NewGlobalRef(cb);
        if (!callbacks) throw std::runtime_error("Cannot retain callbacks");
        jclass type = e->GetObjectClass(cb);
        // 局部引用由 JNI 栈帧兜底释放；成功路径提前释放。
        compile = method(e,type,"compileGeometry","([F[I)J");
        render = method(e,type,"renderGeometry","(JFFJ)V");
        releaseGeometry = method(e,type,"releaseGeometry","(J)V");
        generate = method(e,type,"generateTexture","([BII)J");
        loadTexture = method(e,type,"loadTexture","(Ljava/lang/String;)[J");
        releaseTexture = method(e,type,"releaseTexture","(J)V");
        enableScissor = method(e,type,"enableScissor","(Z)V");
        scissor = method(e,type,"setScissor","(IIII)V");
        transform = method(e,type,"setTransform","([F)V");
        readFile = method(e,type,"readFile","(Ljava/lang/String;)[B");
        action = method(e,type,"onAction","(Ljava/lang/String;)V");
        log = method(e,type,"log","(ILjava/lang/String;)V");
        keyboard = method(e,type,"keyboard","(Z)V");
        e->DeleteLocalRef(type);
        const jsize length = e->GetArrayLength(bytes);
        if (!length) throw std::invalid_argument("Font is empty");
        font.resize(static_cast<size_t>(length));
        e->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(font.data()));
        if (capture()) return;
        // 字体复制归会话所有，必须晚于 Shutdown 释放。
        Rml::SetSystemInterface(this); Rml::SetRenderInterface(this); Rml::SetFileInterface(this);
        initialized = Rml::Initialise();
        if (!initialized || failed) throw std::runtime_error("RmlUi initialization failed");
        Rml::Factory::RegisterEventListenerInstancer(&scriptInstancer);
    }
    void shutdown() {
        JNIEnv* e = env();
        if (!e) return;
        capture();
        closing = true;
        // 先释放文档引擎，再释放回调和字体；清理中的 Java 异常不会中断其他资源释放。
        if (initialized) Rml::Shutdown();
        Rml::SetSystemInterface(nullptr); Rml::SetRenderInterface(nullptr); Rml::SetFileInterface(nullptr);
        if (callbacks) e->DeleteGlobalRef(callbacks);
        raise();
    }
    bool LogMessage(Rml::Log::Type level, const Rml::String& message) override {
        if (!allowed()) return true;
        jstring text = javaString(env(),message);
        if (!capture()) call(log,static_cast<jint>(level),text);
        if (text) env()->DeleteLocalRef(text);
        return true;
    }
    void DeactivateKeyboard() override { call(keyboard,static_cast<jboolean>(false)); }
    template<class Index>
    uintptr_t compileMesh(const Rml::Vertex* vertices, size_t count, const Index* indices, size_t indexCount) {
        if (!allowed()) return 0;
        if (count > static_cast<size_t>(std::numeric_limits<jsize>::max()) / 8 || indexCount > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
            fail(env(),"Geometry exceeds JNI array limit"); capture(); return 0;
        }
        std::vector<jfloat> packed; packed.reserve(count*8);
        for (size_t i = 0; i < count; ++i) {
            const auto& v = vertices[i];
            const float alpha = v.colour.alpha / 255.f;
#ifdef RW_LIBROCKET
            const float factor = alpha / 255.f;
#else
            // RmlUi 6.3 的颜色已经预乘。
            constexpr float factor = 1.f / 255.f;
#endif
            packed.insert(packed.end(), {v.position.x, v.position.y, v.colour.red * factor, v.colour.green * factor,
                v.colour.blue * factor, alpha, v.tex_coord.x, v.tex_coord.y});
        }
        JNIEnv* e = env();
        jfloatArray va = e->NewFloatArray(static_cast<jsize>(packed.size()));
        if (capture()) return 0;
        jintArray ia = e->NewIntArray(static_cast<jsize>(indexCount));
        if (capture()) { e->DeleteLocalRef(va); return 0; }
        if (!packed.empty()) e->SetFloatArrayRegion(va,0,static_cast<jsize>(packed.size()),packed.data());
        if (!capture() && indexCount) {
            // Windows x86 JDK 17 的 jint 是 long，只有类型不同时才需要复制索引。
            if constexpr (std::is_same_v<Index, jint>) {
                e->SetIntArrayRegion(ia, 0, static_cast<jsize>(indexCount), indices);
            } else {
                const std::vector<jint> converted(indices, indices + indexCount);
                e->SetIntArrayRegion(ia, 0, static_cast<jsize>(indexCount), converted.data());
            }
        }
        capture();
        jlong result = callLong(compile,va,ia);
        e->DeleteLocalRef(va); e->DeleteLocalRef(ia);
        return checkedHandle(result);
    }
    uintptr_t checkedHandle(jlong value) {
        if (failed) return 0;
        if (value <= 0 || static_cast<uint64_t>(value) > std::numeric_limits<uintptr_t>::max()) {
            fail(env(),"Callback returned invalid native resource handle"); capture(); return 0;
        }
        return static_cast<uintptr_t>(value);
    }
    uintptr_t loadImage(Rml::Vector2i& dimensions, const Rml::String& path) {
        if (!allowed()) return 0;
        JNIEnv* e = env(); jstring name = javaString(e,path);
        if (capture()) return 0;
        auto data = static_cast<jlongArray>(e->CallObjectMethod(callbacks,loadTexture,name));
        e->DeleteLocalRef(name);
        if (capture()) return 0;
        jlong values[3]{};
        if (!data || e->GetArrayLength(data) != 3) fail(e,"loadTexture must return [handle,width,height]");
        else e->GetLongArrayRegion(data,0,3,values);
        if (data) e->DeleteLocalRef(data);
        if (capture()) return 0;
        if (values[1] <= 0 || values[2] <= 0 || values[1] > std::numeric_limits<int>::max() || values[2] > std::numeric_limits<int>::max()) {
            fail(e,"Invalid texture dimensions"); capture(); return 0;
        }
        dimensions = {static_cast<int>(values[1]),static_cast<int>(values[2])};
        return checkedHandle(values[0]);
    }
    uintptr_t uploadImage(const Rml::byte* pixels, size_t size, Rml::Vector2i dimensions) {
        if (!allowed()) return 0;
        if (size > static_cast<size_t>(std::numeric_limits<jsize>::max())) { fail(env(),"Texture exceeds JNI array limit"); capture(); return 0; }
        JNIEnv* e = env(); jbyteArray data = e->NewByteArray(static_cast<jsize>(size));
        if (capture()) return 0;
        if (size) e->SetByteArrayRegion(data,0,static_cast<jsize>(size),reinterpret_cast<const jbyte*>(pixels));
        capture();
        jlong result = callLong(generate,data,dimensions.x,dimensions.y);
        e->DeleteLocalRef(data);
        return checkedHandle(result);
    }
    void ReleaseTexture(Rml::TextureHandle h) override { call(releaseTexture,static_cast<jlong>(h)); }
    void EnableScissorRegion(bool enable) override { call(enableScissor,static_cast<jboolean>(enable)); }
    Rml::FileHandle Open(const Rml::String& path) override {
        if (!allowed()) return 0;
        JNIEnv* e=env(); jstring name=javaString(e,path);
        if (capture()) return 0;
        auto data=static_cast<jbyteArray>(e->CallObjectMethod(callbacks,readFile,name)); e->DeleteLocalRef(name);
        if (capture()) return 0;
        if (!data) { fail(e,"readFile returned null"); capture(); return 0; }
        File file; file.data.resize(static_cast<size_t>(e->GetArrayLength(data)));
        if (!file.data.empty()) e->GetByteArrayRegion(data,0,static_cast<jsize>(file.data.size()),file.data.data());
        e->DeleteLocalRef(data);
        if (capture()) return 0;
        if (!nextFile) { fail(e,"File handle space exhausted"); capture(); return 0; }
        auto handle=nextFile++; files.emplace(handle,std::move(file)); return handle;
    }
    void Close(Rml::FileHandle h) override { files.erase(h); }
    size_t Read(void* buffer,size_t size,Rml::FileHandle h) override {
        auto it=files.find(h); if(it==files.end()) return 0;
        auto& f=it->second; size=std::min(size,f.data.size()-f.position);
        if(size) std::memcpy(buffer,f.data.data()+f.position,size);
        f.position+=size; return size;
    }
    bool Seek(Rml::FileHandle h,long offset,int origin) override {
        auto it=files.find(h); if(it==files.end()) return false;
        auto& f=it->second;
        int64_t base=origin==SEEK_SET?0:origin==SEEK_CUR?static_cast<int64_t>(f.position):origin==SEEK_END?static_cast<int64_t>(f.data.size()):-1;
        if(base<0 || offset < -base || offset > static_cast<int64_t>(f.data.size())-base) return false;
        f.position=static_cast<size_t>(base+offset); return true;
    }
    size_t Tell(Rml::FileHandle h) override { auto it=files.find(h); return it==files.end()?0:it->second.position; }
    size_t Length(Rml::FileHandle h) override { auto it=files.find(h); return it==files.end()?0:it->second.data.size(); }
};

#ifdef RW_LIBROCKET
#include "RocketMobile.h"
#else
struct Session final : Bridge {
    void prepareDocument(Rml::ElementDocument& target) {
        target.SetClass("smallScreen", context->GetDimensions().y < 800);
        Rml::ElementList elements;
        target.QuerySelectorAll(elements, "[_class], [childclone]");
        // 原版在解析后应用动态 class，避免重复 class 属性被 XML 解析器丢弃。
        for (auto* element : elements) {
            if (element->HasAttribute("_class"))
                element->SetClassNames(element->GetAttribute<Rml::String>("_class", ""));
            if (element->HasAttribute("childclone") && element->GetAttribute<Rml::String>("childclone", "") != "false") {
                element->SetAttribute("childclone", "false");
                auto* child = element->GetFirstChild();
                if (!child) throw std::runtime_error("Original childclone has no child");
                auto clone = child->Clone();
                clone->SetClass("clone", true);
                element->InsertBefore(std::move(clone), child);
            }
        }
    }
    void setup(JNIEnv* e, jobject cb, jbyteArray bytes, int width, int height, float density) {
        initialize(e, cb, bytes);
        if (failed) return;
        if (!Rml::LoadFontFace({font.data(),font.size()}, "Droid Sans Fallback", Rml::Style::FontStyle::Normal, Rml::Style::FontWeight::Auto, true))
            throw std::runtime_error("RmlUi font loading failed");
        context = Rml::CreateContext("rw-rmlui", {width,height});
        if (!context) throw std::runtime_error("RmlUi context creation failed");
        context->SetDensityIndependentPixelRatio(density);
    }
    ~Session() override { shutdown(); }
    double GetElapsedTime() override { return std::chrono::duration<double>(std::chrono::steady_clock::now()-start).count(); }
    void ActivateKeyboard(Rml::Vector2f, float) override { call(keyboard,static_cast<jboolean>(true)); }
    Rml::CompiledGeometryHandle CompileGeometry(Rml::Span<const Rml::Vertex> vertices, Rml::Span<const int> indices) override {
        return compileMesh(vertices.data(), vertices.size(), indices.data(), indices.size());
    }
    void RenderGeometry(Rml::CompiledGeometryHandle h, Rml::Vector2f p, Rml::TextureHandle t) override { call(render,static_cast<jlong>(h),p.x,p.y,static_cast<jlong>(t)); }
    void ReleaseGeometry(Rml::CompiledGeometryHandle h) override { call(releaseGeometry,static_cast<jlong>(h)); }
    Rml::TextureHandle LoadTexture(Rml::Vector2i& dimensions, const Rml::String& path) override {
        return loadImage(dimensions, path);
    }
    Rml::TextureHandle GenerateTexture(Rml::Span<const Rml::byte> pixels, Rml::Vector2i dimensions) override {
        return uploadImage(pixels.data(), pixels.size(), dimensions);
    }
    void SetScissorRegion(Rml::Rectanglei r) override { call(scissor,r.Left(),r.Top(),r.Width(),r.Height()); }
    void SetTransform(const Rml::Matrix4f* matrix) override {
        if (!allowed()) return;
        if (!matrix) { call(transform,static_cast<jfloatArray>(nullptr)); return; }
        // 按列编码，匹配 libGDX Matrix4，与 RmlUi 内部存储配置无关。
        jfloat data[16];
        for (int c=0;c<4;++c) for (int r=0;r<4;++r) data[c*4+r]=matrix->GetColumn(c)[r];
        jfloatArray array=env()->NewFloatArray(16);
        if (capture()) return;
        env()->SetFloatArrayRegion(array,0,16,data); capture(); call(transform,array); env()->DeleteLocalRef(array);
    }
    int modifiers() const {
        using namespace Rml::Input;
        return locks | ((pressed[59]||pressed[60])?KM_SHIFT:0) | ((pressed[113]||pressed[114]||pressed[129]||pressed[130])?KM_CTRL:0)
            | ((pressed[57]||pressed[58])?KM_ALT:0) | ((pressed[63]||pressed[117]||pressed[118])?KM_META:0);
    }
};
Rml::Input::KeyIdentifier keyCode(int code) {
    using namespace Rml::Input;
    if(code>=29 && code<=54) return static_cast<KeyIdentifier>(KI_A+code-29);
    if(code>=7 && code<=16) return static_cast<KeyIdentifier>(KI_0+code-7);
    if(code>=131 && code<=142) return static_cast<KeyIdentifier>(KI_F1+code-131);
    if(code>=144 && code<=153) return static_cast<KeyIdentifier>(KI_NUMPAD0+code-144);
    switch(code) {
        case 4: case 111:return KI_ESCAPE; case 19:return KI_UP; case 20:return KI_DOWN; case 21:return KI_LEFT; case 22:return KI_RIGHT;
        case 55:return KI_OEM_COMMA; case 56:return KI_OEM_PERIOD; case 57:return KI_LMENU; case 58:return KI_RMENU;
        case 59:return KI_LSHIFT; case 60:return KI_RSHIFT; case 61:return KI_TAB; case 62:return KI_SPACE; case 63:return KI_LMETA;
        case 66:return KI_RETURN; case 67:return KI_BACK; case 68:return KI_OEM_3; case 69:return KI_OEM_MINUS; case 70:return KI_OEM_PLUS;
        case 71:return KI_OEM_4; case 72:return KI_OEM_6; case 73:return KI_OEM_5; case 74:return KI_OEM_1; case 75:return KI_OEM_7;
        case 76:return KI_OEM_2; case 82:return KI_APPS; case 92:return KI_PRIOR; case 93:return KI_NEXT; case 112:return KI_DELETE;
        case 113:return KI_LCONTROL; case 114:return KI_RCONTROL; case 115:return KI_CAPITAL; case 116:return KI_SCROLL; case 117:return KI_LMETA; case 118:return KI_RMETA;
        case 120:return KI_SNAPSHOT; case 121:return KI_PAUSE; case 122:return KI_HOME; case 123:return KI_END; case 124:return KI_INSERT;
        case 129:return KI_LCONTROL; case 130:return KI_RCONTROL; case 143:return KI_NUMLOCK; case 154:return KI_DIVIDE;
        case 155:return KI_MULTIPLY; case 156:return KI_SUBTRACT; case 157:return KI_ADD; case 158:return KI_DECIMAL; case 160:return KI_NUMPADENTER;
        default:return KI_UNKNOWN;
    }
}
#endif

std::unique_ptr<Session> active;
std::mutex mutex;
jlong nextHandle=1, activeHandle=0;

void dimensions(int w,int h,float density) {
    if(w<=0 || h<=0 || !std::isfinite(density) || density<=0) throw std::invalid_argument("Invalid viewport dimensions or density");
}
Session& require(jlong handle,bool destroying=false) {
    if(!active || handle<=0 || handle!=activeHandle) throw std::invalid_argument("Stale or invalid RmlUi handle");
    if(active->owner!=std::this_thread::get_id()) throw std::runtime_error("RmlUi call must use the creating render thread");
    if(active->failed && !destroying) throw std::runtime_error("RmlUi callback failed; destroy this session before recreating");
    return *active;
}
template<class F> void boundary(JNIEnv* e,F&& body) {
    // 回调内重入和跨线程并发均拒绝，避免全局 RmlUi 状态被递归销毁。
    std::unique_lock<std::mutex> lock(mutex,std::try_to_lock);
    if(!lock.owns_lock()) { fail(e,"Concurrent or reentrant RmlUi call"); return; }
    try { body(); if(active) active->raise(); }
    catch(const std::exception& error) { if(active && active->owner==std::this_thread::get_id()) active->raise(); fail(e,error.what()); }
    catch(...) { if(active && active->owner==std::this_thread::get_id()) active->raise(); fail(e,"Unknown native RmlUi failure"); }
}
} // namespace

#define JNI_NAME(name) Java_kim_der_relaycn_rwgdx_rmlui_RmlNative_##name
extern "C" {
JNIEXPORT jlong JNICALL JNI_NAME(create)(JNIEnv* e,jclass,jobject cb,jbyteArray font,jint w,jint h,jfloat density) {
    jlong result=0;
    boundary(e,[&] {
        if(active) throw std::runtime_error("Only one RmlUi session may exist");
        dimensions(w,h,density);
        if(nextHandle==std::numeric_limits<jlong>::max()) throw std::runtime_error("Session handle space exhausted");
        auto session=std::make_unique<Session>(); session->setup(e,cb,font,w,h,density);
        if(session->failed) { session->raise(); return; }
        activeHandle=nextHandle++; active=std::move(session); result=activeHandle;
    }); return result;
}
JNIEXPORT void JNICALL JNI_NAME(render)(JNIEnv* e,jclass,jlong h) {
    boundary(e,[&] { auto& s=require(h); if(!s.context->Update()) throw std::runtime_error("RmlUi update failed");
        if(!s.failed && !s.context->Render()) throw std::runtime_error("RmlUi render failed"); });
}
#ifndef RW_LIBROCKET
JNIEXPORT void JNICALL JNI_NAME(loadFontFace)(JNIEnv* e,jclass,jlong h,jstring path,jstring family,jstring style,jint weight,jboolean fallback) {
    boundary(e,[&] {
        auto& s=require(h);
        const auto source=utf8(e,path), name=utf8(e,family), faceStyle=utf8(e,style);
        if(e->ExceptionCheck()) return;
        if(source.empty() || name.empty()) throw std::invalid_argument("Font path and family are required");
        if(faceStyle!="normal" && faceStyle!="italic") throw std::invalid_argument("Invalid font style: "+faceStyle);
        if(weight<1 || weight>1000) throw std::invalid_argument("Invalid font weight");
        // 路径加载复用 FileInterface，并由 RmlUi 管理字体副本的生命周期。
        const bool loaded=Rml::LoadFontFace(source,name,
            faceStyle=="italic"?Rml::Style::FontStyle::Italic:Rml::Style::FontStyle::Normal,
            static_cast<Rml::Style::FontWeight>(weight),static_cast<bool>(fallback));
        if(!loaded || s.failed) throw std::runtime_error("RmlUi font loading failed: "+source);
    });
}
JNIEXPORT void JNICALL JNI_NAME(loadDocumentPath)(JNIEnv* e,jclass,jlong h,jstring path) {
    boundary(e,[&] { auto& s=require(h); auto source=utf8(e,path); if(e->ExceptionCheck()) return;
        s.context->ProcessMouseLeave(); s.context->ProcessMouseButtonUp(0,0); s.pressed.fill(false);
        auto* document=s.context->LoadDocument(source);
        if(!document || s.failed) throw std::runtime_error("RmlUi document path loading failed: " + source);
        // 触摸已经逐帧给出了手指的位移，额外的滚轮缓动会让列表滞后于手指。
        const auto behaviour = source.rfind("rw-mobile/", 0) == 0 ? Rml::ScrollBehavior::Instant : Rml::ScrollBehavior::Auto;
        s.context->SetDefaultScrollBehavior(behaviour, 1.f);
        s.prepareDocument(*document);
        if(s.document) s.document->Close();
        s.document=document; document->Show(); s.context->Update(); });
}
#else
JNIEXPORT void JNICALL JNI_NAME(loadDocumentPath)(JNIEnv* e,jclass,jlong h,jstring path) {
    boundary(e, [&] { require(h).loadDocument(utf8(e, path)); });
}
#endif
JNIEXPORT jstring JNICALL JNI_NAME(getAttribute)(JNIEnv* e,jclass,jlong h,jstring id,jstring name) {
    jstring result=nullptr; boundary(e,[&] { auto& s=require(h);
        auto* element=s.document?s.document->GetElementById(utf8(e,id)):nullptr;
        if(!element) return;
        const auto attribute=utf8(e,name);
        if(attribute=="value") {
            if(auto* control=dynamic_cast<FormControl*>(element)) { result=javaString(e,control->GetValue()); return; }
        }
        if(!element->HasAttribute(attribute)) return;
        result=javaString(e,element->GetAttribute<Rml::String>(attribute,"")); }); return result;
}
JNIEXPORT void JNICALL JNI_NAME(setAttribute)(JNIEnv* e,jclass,jlong h,jstring id,jstring name,jstring value) {
    boundary(e,[&] { auto& s=require(h); auto* element=s.document?s.document->GetElementById(utf8(e,id)):nullptr;
        if(!element) throw std::invalid_argument("RmlUi element not found");
        const auto attribute=utf8(e,name), content=utf8(e,value);
        if(attribute=="value") {
            if(auto* control=dynamic_cast<FormControl*>(element)) { control->SetValue(content); return; }
        }
        if(attribute=="checked" && content=="false") element->RemoveAttribute(attribute);
        else element->SetAttribute(attribute,content); });
}
JNIEXPORT jstring JNICALL JNI_NAME(getInnerRml)(JNIEnv* e,jclass,jlong h,jstring id) {
    jstring result=nullptr; boundary(e,[&] { auto& s=require(h); auto* element=s.document?s.document->GetElementById(utf8(e,id)):nullptr;
        if(!element) return;
        result=javaString(e,element->GetInnerRML()); }); return result;
}
JNIEXPORT void JNICALL JNI_NAME(setInnerRml)(JNIEnv* e,jclass,jlong h,jstring id,jstring value) {
    boundary(e, [&] {
        auto& s = require(h);
        auto* element = s.document ? s.document->GetElementById(utf8(e,id)) : nullptr;
        if (!element) throw std::invalid_argument("RML element not found");
#ifdef RW_LIBROCKET
        s.includeCharacters(e, value);
#endif
        element->SetInnerRML(utf8(e,value));
#ifdef RW_LIBROCKET
        s.sizeButtons(*element);
#endif
    });
}
#ifdef RW_LIBROCKET
JNIEXPORT void JNICALL JNI_NAME(resize)(JNIEnv* e,jclass,jlong h,jint w,jint height,jfloat density) {
    boundary(e, [&] {
        dimensions(w, height, density);
        require(h).resize(w, height, density);
    });
}
JNIEXPORT jboolean JNICALL JNI_NAME(pointerMove)(JNIEnv* e,jclass,jlong h,jint x,jint y) {
    jboolean result = false;
    boundary(e, [&] {
        auto& s = require(h);
        s.context->ProcessMouseMove(x, y, 0);
        result = s.context->GetHoverElement() != nullptr;
    });
    return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(pointerButton)(JNIEnv* e,jclass,jlong h,jint button,jboolean down) {
    jboolean result = false;
    boundary(e, [&] {
        auto& s = require(h);
        if (button < 0 || button > 2) return;
        if (down) s.context->ProcessMouseButtonDown(button, 0);
        else s.context->ProcessMouseButtonUp(button, 0);
        result = s.context->GetHoverElement() != nullptr;
    });
    return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(scroll)(JNIEnv* e,jclass,jlong h,jfloat x,jfloat y) {
    jboolean result = false;
    boundary(e, [&] {
        if (!std::isfinite(x) || !std::isfinite(y)) throw std::invalid_argument("Invalid wheel delta");
        result = require(h).scroll(y);
    });
    return result;
}
#else
JNIEXPORT jboolean JNICALL JNI_NAME(escape)(JNIEnv* e,jclass,jlong h) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); if(!s.document) return;
        if(auto* element=s.document->QuerySelector("[click_on_escape]")) { element->Click(); result=true; } }); return result;
}
JNIEXPORT void JNICALL JNI_NAME(resize)(JNIEnv* e,jclass,jlong h,jint w,jint height,jfloat density) {
    boundary(e,[&] { auto& s=require(h); dimensions(w,height,density); s.context->SetDimensions({w,height}); s.context->SetDensityIndependentPixelRatio(density); });
}
JNIEXPORT jboolean JNICALL JNI_NAME(pointerMove)(JNIEnv* e,jclass,jlong h,jint x,jint y) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); result=!s.context->ProcessMouseMove(x,y,s.modifiers()); }); return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(pointerButton)(JNIEnv* e,jclass,jlong h,jint button,jboolean down) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); if(button<0 || button>2) return;
        result=!(down?s.context->ProcessMouseButtonDown(button,s.modifiers()):s.context->ProcessMouseButtonUp(button,s.modifiers())); }); return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(scroll)(JNIEnv* e,jclass,jlong h,jfloat x,jfloat y) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); if(!std::isfinite(x)||!std::isfinite(y)) throw std::invalid_argument("Invalid wheel delta");
        result=!s.context->ProcessMouseWheel(Rml::Vector2f{x,y},s.modifiers()); }); return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(key)(JNIEnv* e,jclass,jlong h,jint code,jboolean down) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); const auto key=keyCode(code); if(key==Rml::Input::KI_UNKNOWN) return;
        if(code>=0 && code<256) {
            if(down&&!s.pressed[code]) { if(code==115) s.locks^=Rml::Input::KM_CAPSLOCK; if(code==143) s.locks^=Rml::Input::KM_NUMLOCK; if(code==116) s.locks^=Rml::Input::KM_SCROLLLOCK; }
            s.pressed[code]=down;
        }
        result=!(down?s.context->ProcessKeyDown(key,s.modifiers()):s.context->ProcessKeyUp(key,s.modifiers())); }); return result;
}
JNIEXPORT jboolean JNICALL JNI_NAME(text)(JNIEnv* e,jclass,jlong h,jstring value) {
    jboolean result=false; boundary(e,[&] { auto& s=require(h); auto text=utf8(e,value); if(!e->ExceptionCheck()) result=!s.context->ProcessTextInput(text); }); return result;
}
#endif
JNIEXPORT void JNICALL JNI_NAME(destroy)(JNIEnv* e,jclass,jlong h) {
    boundary(e,[&] { require(h,true); activeHandle=0; active.reset(); });
}
}
