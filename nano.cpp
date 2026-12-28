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
}

static std::string utf8(JNIEnv *env, jbyteArray a) {
    std::string s(env->GetArrayLength(a), '\0');
    env->GetByteArrayRegion(a, 0, s.size(), reinterpret_cast<jbyte *>(s.data()));
    return s;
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
    auto bytes = env->NewByteArray(result.size());
    if (bytes) env->SetByteArrayRegion(bytes, 0, result.size(),
        reinterpret_cast<const jbyte *>(result.data()));
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_jp_tenari_flick_Nano_close(JNIEnv *, jclass, jlong handle) {
    mitsume_ggml_close(reinterpret_cast<void *>(handle));
}
