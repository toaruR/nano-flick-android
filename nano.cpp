#include <jni.h>
#include <string>
#include <cstdlib>

// C ABI of the pinned mitsume-ggml/src/ffi.rs.
extern "C" {
struct Config { const char *dir; int device, quant, threads; };
struct Candidate { char *text; float score; bool english, user; };
struct List { Candidate *items; size_t count; };
void *mitsume_ggml_open(const Config *);
void mitsume_ggml_close(void *);
void mitsume_ggml_reset_live(void *);
int mitsume_ggml_convert_live(void *, const char *, const char *, unsigned, List *);
void mitsume_ggml_candidate_list_free(List *);
void *nano_clauses_open(void *, const char *, const char *, const char *);
void nano_clauses_free(void *);
size_t nano_clauses_count(const void *);
size_t nano_clauses_length(const void *, size_t);
char *nano_clauses_text(const void *, size_t);
void nano_string_free(char *);
bool nano_clauses_resize(void *, void *, size_t, int);
int nano_clauses_options(void *, void *, size_t, unsigned, List *);
int nano_clauses_all(void *, void *, unsigned, List *);
}

static std::string utf8(JNIEnv *env, jbyteArray a) {
    std::string s(env->GetArrayLength(a), '\0');
    env->GetByteArrayRegion(a, 0, s.size(), reinterpret_cast<jbyte *>(s.data()));
    return s;
}

static jbyteArray bytes(JNIEnv *env, const std::string &text) {
    auto result = env->NewByteArray(text.size());
    if (result) env->SetByteArrayRegion(result, 0, text.size(),
        reinterpret_cast<const jbyte *>(text.data()));
    return result;
}

static void setText(JNIEnv *env, jobjectArray array, jsize i, const std::string &text) {
    auto value = bytes(env, text);
    env->SetObjectArrayElement(array, i, value);
    env->DeleteLocalRef(value);
}

extern "C" JNIEXPORT jlong JNICALL
Java_jp_tenari_flick_Nano_open(JNIEnv *env, jclass, jbyteArray path) {
    auto dir = utf8(env, path);
    setenv("TMPDIR", dir.c_str(), 1);
    Config config{dir.c_str(), 1, 2, 2};
    return reinterpret_cast<jlong>(mitsume_ggml_open(&config));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_jp_tenari_flick_Nano_convert(JNIEnv *env, jclass, jlong handle,
                                jbyteArray context, jbyteArray reading, jboolean reset) {
    auto rt = reinterpret_cast<void *>(handle);
    if (reset) mitsume_ggml_reset_live(rt);
    List list{};
    if (mitsume_ggml_convert_live(rt, utf8(env, context).c_str(),
            utf8(env, reading).c_str(), 10, &list)) return nullptr;
    std::string result;
    for (size_t i = 0; i < list.count; ++i) {
        result += list.items[i].text;
        result += '\n';
    }
    mitsume_ggml_candidate_list_free(&list);
    return bytes(env, result);
}

extern "C" JNIEXPORT jlong JNICALL
Java_jp_tenari_flick_Nano_openClauses(JNIEnv *env, jclass, jlong handle,
        jbyteArray context, jbyteArray reading, jbyteArray shown) {
    return reinterpret_cast<jlong>(nano_clauses_open(reinterpret_cast<void *>(handle),
        utf8(env, context).c_str(), utf8(env, reading).c_str(), utf8(env, shown).c_str()));
}

extern "C" JNIEXPORT void JNICALL
Java_jp_tenari_flick_Nano_freeClauses(JNIEnv *, jclass, jlong clauses) {
    nano_clauses_free(reinterpret_cast<void *>(clauses));
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_jp_tenari_flick_Nano_segments(JNIEnv *env, jclass, jlong handle, jlong clauses,
        jint index, jint delta) {
    auto state = reinterpret_cast<void *>(clauses);
    if (delta && !nano_clauses_resize(reinterpret_cast<void *>(handle), state, index, delta)) return nullptr;
    auto count = nano_clauses_count(state);
    auto result = env->NewObjectArray(2 * count, env->FindClass("[B"), nullptr);
    if (!result) return nullptr;
    for (size_t i = 0; i < count; ++i) {
        setText(env, result, 2 * i, std::to_string(nano_clauses_length(state, i)));
        auto text = nano_clauses_text(state, i);
        setText(env, result, 2 * i + 1, text ? text : "");
        nano_string_free(text);
    }
    return result;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_jp_tenari_flick_Nano_options(JNIEnv *env, jclass, jlong handle, jlong clauses, jint index) {
    auto runtime = reinterpret_cast<void *>(handle);
    auto state = reinterpret_cast<void *>(clauses);
    List list{};
    int error = index < 0 ? nano_clauses_all(runtime, state, 300, &list)
                         : nano_clauses_options(runtime, state, index, 300, &list);
    if (error) return nullptr;
    auto result = env->NewObjectArray(list.count, env->FindClass("[B"), nullptr);
    if (result) for (size_t i = 0; i < list.count; ++i) setText(env, result, i, list.items[i].text);
    mitsume_ggml_candidate_list_free(&list);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_jp_tenari_flick_Nano_close(JNIEnv *, jclass, jlong handle) {
    mitsume_ggml_close(reinterpret_cast<void *>(handle));
}
