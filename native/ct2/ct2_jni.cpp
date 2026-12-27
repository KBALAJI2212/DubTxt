// quickmt models: SentencePiece text splitting + CTranslate2.
#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>
#include <memory>
#include "jni_text.h"

namespace {
struct Model {
  sentencepiece::SentencePieceProcessor source, target;
  std::unique_ptr<ctranslate2::Translator> translator;
};
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeCt2_open(JNIEnv* env, jobject, jbyteArray jdir, jint threads) {
  try {
    const std::string dir = to_string(env, jdir);
    auto m = std::make_unique<Model>();
    if (!m->source.Load(dir + "/src.spm.model").ok() || !m->target.Load(dir + "/tgt.spm.model").ok())
      throw std::runtime_error("could not read the text model");
    ctranslate2::ReplicaPoolConfig config;
    config.num_threads_per_replica = threads;
    ctranslate2::models::ModelLoader loader(dir);
    loader.compute_type = ctranslate2::ComputeType::INT8;
    m->translator = std::make_unique<ctranslate2::Translator>(loader, config);
    return reinterpret_cast<jlong>(m.release());
  } catch (const std::exception& e) {
    raise(env, e.what());
    return 0;
  }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeCt2_translate(JNIEnv* env, jobject, jlong handle, jbyteArray jtext, jbyteArray jstart) {
  try {
    auto* m = reinterpret_cast<Model*>(handle);
    std::vector<std::string> pieces;
    m->source.Encode(to_string(env, jtext), &pieces);
    // Words already on screen: the translation continues from them.
    std::vector<std::string> start;
    m->target.Encode(to_string(env, jstart), &start);
    ctranslate2::TranslationOptions options;
    options.beam_size = 1;
    options.max_decoding_length = 160;
    std::string out;
    m->target.Decode(m->translator->translate_batch({pieces}, {start}, options)[0].output(), &out);
    return to_bytes(env, out);
  } catch (const std::exception& e) {
    raise(env, e.what());
    return nullptr;
  }
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeCt2_close(JNIEnv*, jobject, jlong handle) {
  delete reinterpret_cast<Model*>(handle);
}
