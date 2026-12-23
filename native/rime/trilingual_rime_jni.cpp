/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Minimal Android bridge authored for this project against librime's public BSD-3-Clause C API.
 */

#include <jni.h>
#include <rime_api.h>

#include <algorithm>
#include <mutex>
#include <string>
#include <vector>

namespace {

std::mutex g_mutex;
RimeApi* g_api = nullptr;
RimeSessionId g_session = 0;
bool g_initialized = false;

std::string utf8(JNIEnv* env, jstring value) {
  if (!value) return {};
  const char* chars = env->GetStringUTFChars(value, nullptr);
  if (!chars) return {};
  std::string result(chars);
  env->ReleaseStringUTFChars(value, chars);
  return result;
}

void close_session() {
  if (g_api && g_session) {
    g_api->destroy_session(g_session);
    g_session = 0;
  }
}

bool prepare(const std::string& schema, const std::string& input) {
  if (!g_initialized || !g_api) return false;
  if (!g_session) g_session = g_api->create_session();
  if (!g_session) return false;
  g_api->clear_composition(g_session);
  if (!g_api->select_schema(g_session, schema.c_str())) return false;
  for (unsigned char key : input) {
    if (key < 0x20 || key > 0x7e || !g_api->process_key(g_session, key, 0)) return false;
  }
  return true;
}

std::vector<std::string> candidates(int limit) {
  std::vector<std::string> result;
  if (limit <= 0) return result;
  RimeCandidateListIterator iterator{};
  if (!g_api->candidate_list_begin(g_session, &iterator)) return result;
  while (static_cast<int>(result.size()) < limit && g_api->candidate_list_next(&iterator)) {
    const char* text = iterator.candidate.text;
    if (text && *text) result.emplace_back(text);
  }
  g_api->candidate_list_end(&iterator);
  return result;
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_patrickgold_florisboard_ime_nlp_pinyin_NativeRimeBridge_nativeInitialize(
    JNIEnv* env, jobject, jstring shared_dir, jstring user_dir) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_initialized) return JNI_TRUE;
  const std::string shared = utf8(env, shared_dir);
  const std::string user = utf8(env, user_dir);
  if (shared.empty() || user.empty()) return JNI_FALSE;

  g_api = rime_get_api();
  if (!g_api) return JNI_FALSE;
  RIME_STRUCT(RimeTraits, traits);
  traits.shared_data_dir = shared.c_str();
  traits.user_data_dir = user.c_str();
  traits.log_dir = user.c_str();
  traits.app_name = "rime.trilingual_keyboard";
  traits.distribution_name = "Trilingual Keyboard";
  traits.distribution_code_name = "trilingual-keyboard";
  traits.distribution_version = "1";
  g_api->setup(&traits);
  g_api->initialize(&traits);
  if (g_api->start_maintenance(true)) g_api->join_maintenance_thread();
  g_session = g_api->create_session();
  g_initialized = g_session != 0;
  return g_initialized ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_patrickgold_florisboard_ime_nlp_pinyin_NativeRimeBridge_nativeQuery(
    JNIEnv* env, jobject, jstring schema_id, jstring input_text, jint limit) {
  std::lock_guard<std::mutex> lock(g_mutex);
  std::vector<std::string> result;
  if (prepare(utf8(env, schema_id), utf8(env, input_text))) {
    result = candidates(std::clamp(static_cast<int>(limit), 0, 128));
  }
  jclass string_class = env->FindClass("java/lang/String");
  jobjectArray array = env->NewObjectArray(result.size(), string_class, nullptr);
  for (size_t index = 0; index < result.size(); ++index) {
    jstring value = env->NewStringUTF(result[index].c_str());
    env->SetObjectArrayElement(array, index, value);
    env->DeleteLocalRef(value);
  }
  return array;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_patrickgold_florisboard_ime_nlp_pinyin_NativeRimeBridge_nativeLearn(
    JNIEnv* env, jobject, jstring schema_id, jstring input_text, jstring selected_text, jint limit) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!prepare(utf8(env, schema_id), utf8(env, input_text))) return JNI_FALSE;
  const std::string selected = utf8(env, selected_text);
  RimeCandidateListIterator iterator{};
  if (!g_api->candidate_list_begin(g_session, &iterator)) return JNI_FALSE;
  int index = 0;
  int found = -1;
  while (index < std::clamp(static_cast<int>(limit), 0, 256) &&
         g_api->candidate_list_next(&iterator)) {
    const char* text = iterator.candidate.text;
    if (text && selected == text) {
      found = index;
      break;
    }
    ++index;
  }
  g_api->candidate_list_end(&iterator);
  if (found < 0 || !g_api->select_candidate(g_session, found)) return JNI_FALSE;
  return g_api->commit_composition(g_session) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_patrickgold_florisboard_ime_nlp_pinyin_NativeRimeBridge_nativeFinalize(
    JNIEnv*, jobject) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_api) return;
  close_session();
  if (g_initialized) g_api->finalize();
  g_initialized = false;
  g_api = nullptr;
}
