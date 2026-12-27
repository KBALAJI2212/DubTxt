// Text crosses JNI as UTF-8 byte arrays: JNI's own strings use a modified UTF-8.
#pragma once
#include <jni.h>
#include <string>

inline std::string to_string(JNIEnv* env, jbyteArray a) {
  std::string s(env->GetArrayLength(a), '\0');
  env->GetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<jbyte*>(&s[0]));
  return s;
}

inline jbyteArray to_bytes(JNIEnv* env, const std::string& s) {
  jbyteArray a = env->NewByteArray((jsize) s.size());
  if (a) env->SetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<const jbyte*>(s.data()));
  return a;
}

inline void raise(JNIEnv* env, const std::string& message) {
  env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message.c_str());
}
