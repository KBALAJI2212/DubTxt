// GGUF models. voxnexus-mt.cpp is a llama.cpp fork, so one library runs the chat-style
// translators (Hy-MT, LFM2) and the VoxNexus encoder-decoder model.
#include <llama.h>
#include <voxnexus-mt.h>
#include <algorithm>
#include <memory>
#include <mutex>
#include <vector>
#include "jni_text.h"

namespace {
struct Chat {
  llama_model* model = nullptr;
  llama_context* context = nullptr;
  std::vector<llama_token> past;
  ~Chat() {
    if (context) llama_free(context);
    if (model) llama_model_free(model);
  }
};
constexpr int kContext = 1024;
constexpr int kMaxOutput = 160;
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_openChat(JNIEnv* env, jobject, jbyteArray jpath, jint threads) {
  static std::once_flag once;
  std::call_once(once, [] {
    llama_log_set([](ggml_log_level, const char*, void*) {}, nullptr);
    llama_backend_init();
  });
  auto c = std::make_unique<Chat>();
  c->model = llama_model_load_from_file(to_string(env, jpath).c_str(), llama_model_default_params());
  if (!c->model) { raise(env, "could not load the model"); return 0; }
  llama_context_params p = llama_context_default_params();
  p.n_ctx = kContext;
  p.n_batch = kContext;
  p.n_threads = p.n_threads_batch = threads;
  c->context = llama_init_from_model(c->model, p);
  if (!c->context) { raise(env, "not enough memory for the model"); return 0; }
  return reinterpret_cast<jlong>(c.release());
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_chat(JNIEnv* env, jobject, jlong handle, jbyteArray jprompt) {
  auto* c = reinterpret_cast<Chat*>(handle);
  const llama_vocab* vocab = llama_model_get_vocab(c->model);
  const std::string prompt = to_string(env, jprompt);
  std::vector<llama_token> tokens(prompt.size() + 8);
  const int n = llama_tokenize(vocab, prompt.data(), (int) prompt.size(), tokens.data(), (int) tokens.size(), false, true);
  if (n <= 0 || n + kMaxOutput > kContext) { raise(env, "the sentence is too long"); return nullptr; }
  tokens.resize(n);

  // The instruction is the same every time, so its work is reused when the model allows it.
  size_t keep = 0;
  while (keep < c->past.size() && keep + 1 < tokens.size() && c->past[keep] == tokens[keep]) keep++;
  llama_memory_t memory = llama_get_memory(c->context);
  if (keep == 0 || !llama_memory_seq_rm(memory, 0, (llama_pos) keep, -1)) {
    llama_memory_clear(memory, true);
    keep = 0;
  }
  c->past.clear();
  if (llama_decode(c->context, llama_batch_get_one(tokens.data() + keep, (int) (tokens.size() - keep)))) {
    raise(env, "translation failed");
    return nullptr;
  }
  std::string out;
  const int size = llama_vocab_n_tokens(vocab);
  for (int i = 0; i < kMaxOutput; i++) {
    const float* logits = llama_get_logits_ith(c->context, -1);
    llama_token next = (llama_token) (std::max_element(logits, logits + size) - logits);
    if (llama_vocab_is_eog(vocab, next)) break;
    char piece[256];
    const int len = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
    if (len > 0) out.append(piece, len);
    if (llama_decode(c->context, llama_batch_get_one(&next, 1))) break;
  }
  c->past = tokens;
  return to_bytes(env, out);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_closeChat(JNIEnv*, jobject, jlong handle) {
  delete reinterpret_cast<Chat*>(handle);
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_openVox(JNIEnv* env, jobject, jbyteArray jpath, jint threads) {
  voxnexus_mt_params p = voxnexus_mt_default_params();
  p.n_threads = p.n_threads_batch = threads;
  p.max_output_tokens = kMaxOutput;
  voxnexus_mt_context* c = nullptr;
  if (voxnexus_mt_init(to_string(env, jpath).c_str(), &p, &c) != VOXNEXUS_MT_OK) {
    raise(env, voxnexus_mt_last_error());
    return 0;
  }
  return reinterpret_cast<jlong>(c);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_vox(JNIEnv* env, jobject, jlong handle, jbyteArray jtext, jbyteArray jsource) {
  voxnexus_mt_result r{};
  const auto status = voxnexus_mt_translate(reinterpret_cast<voxnexus_mt_context*>(handle),
      to_string(env, jtext).c_str(), to_string(env, jsource).c_str(), "en", &r);
  if (status != VOXNEXUS_MT_OK) { raise(env, voxnexus_mt_last_error()); return nullptr; }
  jbyteArray out = to_bytes(env, r.text ? r.text : "");
  voxnexus_mt_result_free(&r);
  return out;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_kbalaji2212_dubtxt_NativeLlm_closeVox(JNIEnv*, jobject, jlong handle) {
  voxnexus_mt_free(reinterpret_cast<voxnexus_mt_context*>(handle));
}
