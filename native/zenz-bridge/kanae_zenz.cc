#pragma GCC visibility push(default)
#include "kanae_zenz.h"
#pragma GCC visibility pop

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>
#include <thread>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace {

using Tokens = std::vector<llama_token>;
using Clock = std::chrono::steady_clock;

// 文脈40字、読み60字、変換結果60字に、比べる候補の分を足しても余る大きさ
constexpr uint32_t kContext = 512;
// kanae-core の MAX_COMPARED と同じ。1つ増やすごとに、計算に使うメモリが約 2.4MB 増える
constexpr uint32_t kMaxCandidates = 8;

struct FreeModel { void operator()(llama_model* m) const { llama_model_free(m); } };
struct FreeContext { void operator()(llama_context* c) const { llama_free(c); } };

void Log(ggml_log_level level, const char* text, void*) {
  if (level != GGML_LOG_LEVEL_ERROR) return;
#ifdef __ANDROID__
  __android_log_write(ANDROID_LOG_ERROR, "KanaeZenz", text);
#else
  std::fputs(text, stderr);
#endif
}

// 遅いコアが混ざると、短い計算のたびに待たされる。一番遅い組を除いた数にする
int FastCores() {
  const int all = std::max(1u, std::thread::hardware_concurrency());
  std::vector<long> speeds;
  for (int i = 0; i < all; ++i) {
    const std::string path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
    long khz = 0;
    if (FILE* f = std::fopen(path.c_str(), "r")) {
      if (std::fscanf(f, "%ld", &khz) != 1) khz = 0;
      std::fclose(f);
    }
    if (khz > 0) speeds.push_back(khz);
  }
  int fast = all;
  if (!speeds.empty()) {
    const long slowest = *std::min_element(speeds.begin(), speeds.end());
    const int count = std::count_if(speeds.begin(), speeds.end(), [&](long s) { return s > slowest; });
    if (count > 0) fast = count;
  }
  return std::clamp(fast, 1, 4);
}

// 学習データの前処理に合わせる。空白は全角に、改行はなくす
std::string Normalize(const std::string& text) {
  std::string out;
  for (char c : text) {
    if (c == ' ') out += "\u3000";
    else if (c != '\n' && c != '\r') out += c;
  }
  return out;
}

}  // namespace

struct KanaeZenz {
  std::unique_ptr<llama_model, FreeModel> model;
  std::unique_ptr<llama_context, FreeContext> context;
  const llama_vocab* vocab;
  int32_t n_vocab;
  llama_token eos;
  llama_token reading_mark;
  llama_batch batch;
  // 系列 0 に読み込んである字の並び
  Tokens read;

  // 途中の状態の控え。計算をやめて系列を捨てても残るように、llama.cpp の外に置く
  struct Saved {
    Tokens tokens;
    std::vector<uint8_t> state;
  };
  // 前の文まで、読みまで、変換結果の途中まで。次のキーを打つと読みが、次の文節に進むと変換結果が変わる
  enum { kContextEnd, kReadingEnd, kResult, kSavedCount };
  Saved saved[kSavedCount];

  llama_memory_t Memory() const { return llama_get_memory(context.get()); }
  Clock::time_point deadline;
  const int32_t* stop = nullptr;

  ~KanaeZenz() { llama_batch_free(batch); }

  bool Stopped() const {
    return (stop && __atomic_load_n(stop, __ATOMIC_RELAXED)) || Clock::now() >= deadline;
  }

  void Begin(KanaeZenzLimit limit) {
    deadline = Clock::now() + std::chrono::milliseconds(limit.ms);
    stop = limit.stop;
  }

  // 途中でやめると、読み込んだ範囲がわからなくなるので、全部捨てる
  bool Fail() {
    llama_memory_clear(Memory(), true);
    read.clear();
    return false;
  }

  Tokens Tokenize(const std::string& text) const {
    Tokens tokens(text.size() + 1);
    const int n = llama_tokenize(vocab, text.data(), text.size(), tokens.data(), tokens.size(), false, false);
    tokens.resize(std::max(n, 0));
    return tokens;
  }

  Tokens Prompt(const char* text) const {
    // 文の初めの印は付けない。付けると、前の文があるときに答えが壊れる
    return Tokenize(Normalize(text));
  }

  std::string Piece(llama_token token) const {
    char buffer[64];
    const int n = llama_token_to_piece(vocab, token, buffer, sizeof buffer, 0, false);
    return std::string(buffer, std::max(n, 0));
  }

  void Add(llama_token token, llama_pos pos, llama_seq_id seq, bool logits) {
    const int i = batch.n_tokens++;
    batch.token[i] = token;
    batch.pos[i] = pos;
    batch.n_seq_id[i] = 1;
    batch.seq_id[i][0] = seq;
    batch.logits[i] = logits;
  }

  bool Decode() {
    if (batch.n_tokens == 0) return true;
    return !Stopped() && llama_decode(context.get(), batch) == 0;
  }

  // 系列 0 を、読み終えている字の続きの end 番目の手前まで進め、そこの状態を控える
  bool Advance(const Tokens& tokens, size_t end, Saved& slot) {
    if (read.size() < end) {
      batch.n_tokens = 0;
      for (size_t i = read.size(); i < end; ++i) Add(tokens[i], i, 0, false);
      if (!Decode()) return Fail();
      read.assign(tokens.begin(), tokens.begin() + end);
    }
    if (slot.tokens == read) return true;
    slot.tokens.clear();
    slot.state.resize(llama_state_seq_get_size(context.get(), 0));
    if (llama_state_seq_get_data(context.get(), slot.state.data(), slot.state.size(), 0) == 0) return Fail();
    slot.tokens = read;
    return true;
  }

  // 系列 0 を tokens にする。from 番目より後ろは、その次の字の確率も求める。
  // 求めた確率は、batch の中で最後の (tokens.size() - from) 個にある。prompt は、変換結果の手前までの字の数。
  //
  // nagamochi は再帰型で、読んだ分の一部だけを取り消すことができない。控えのうち使える一番長いものから読み直す
  bool Load(const Tokens& tokens, size_t from, size_t prompt) {
    if (tokens.size() >= kContext) return false;
    const auto fits = [&](const Tokens& t) {
      return t.size() <= from && std::equal(t.begin(), t.end(), tokens.begin());
    };
    const Saved* best = nullptr;
    size_t base = fits(read) ? read.size() : 0;
    for (const Saved& s : saved) {
      if (fits(s.tokens) && s.tokens.size() > base) best = &s, base = s.tokens.size();
    }
    if (best || read.size() != base) {
      llama_memory_seq_rm(Memory(), 0, -1, -1);
      read.clear();
      if (best) {
        if (llama_state_seq_set_data(context.get(), best->state.data(), best->state.size(), 0) == 0) return Fail();
        read = best->tokens;
      }
    }
    // 読みの始まりの印の手前
    const size_t context_end = std::find(tokens.begin(), tokens.begin() + prompt, reading_mark) - tokens.begin();
    if (read.size() < context_end && context_end < from && !Advance(tokens, context_end, saved[kContextEnd])) return false;
    if (from > 0 && !Advance(tokens, from, saved[from < prompt ? kReadingEnd : kResult])) return false;
    batch.n_tokens = 0;
    for (size_t i = from; i < tokens.size(); ++i) Add(tokens[i], i, 0, true);
    if (!Decode()) return Fail();
    read = tokens;
    return true;
  }

  const float* Logits(int i) const { return llama_get_logits_ith(context.get(), i); }

  // 一番ありそうな字との差。同じ字なら 0
  float Gap(const float* logits, llama_token token) const {
    return *std::max_element(logits, logits + n_vocab) - logits[token];
  }

  float LogProbability(const float* logits, llama_token token) const {
    const float top = *std::max_element(logits, logits + n_vocab);
    double sum = 0;
    for (int i = 0; i < n_vocab; ++i) sum += std::exp(logits[i] - top);
    return logits[token] - top - std::log(sum);
  }
};

uint32_t kanae_zenz_abi(void) { return KANAE_ZENZ_ABI; }

KanaeZenz* kanae_zenz_open(const char* path, int threads) {
  llama_log_set(Log, nullptr);
  llama_model_params model_params = llama_model_default_params();
  model_params.n_gpu_layers = 0;
  // ファイルが名乗る区切り方「gpt2-small-japanese-char」を、llama.cpp は知らない。
  // 語彙は1文字ずつで、文字をまたぐつなぎ方がないので、ふつうの gpt-2 の区切り方で同じ結果になる。
  llama_model_kv_override overrides[2] = {};
  overrides[0].tag = LLAMA_KV_OVERRIDE_TYPE_STR;
  std::strcpy(overrides[0].key, "tokenizer.ggml.pre");
  std::strcpy(overrides[0].val_str, "gpt-2");
  model_params.kv_overrides = overrides;
  std::unique_ptr<llama_model, FreeModel> model(llama_model_load_from_file(path, model_params));
  if (!model) return nullptr;

  llama_context_params params = llama_context_default_params();
  params.n_ctx = kContext;
  params.n_batch = kContext;
  params.n_ubatch = kContext;
  params.n_seq_max = kMaxCandidates + 1;
  params.n_threads = params.n_threads_batch = threads > 0 ? threads : FastCores();
  std::unique_ptr<llama_context, FreeContext> context(llama_init_from_model(model.get(), params));
  if (!context) return nullptr;

  auto* h = new KanaeZenz{};
  h->vocab = llama_model_get_vocab(model.get());
  h->n_vocab = llama_vocab_n_tokens(h->vocab);
  // 終わりの印は、ファイルに書いてある番号に頼らず、文字で探す。前に使っていた Zenz では1つずれていた
  h->eos = llama_vocab_eos(h->vocab);
  for (int i = 0; i < h->n_vocab; ++i) {
    if (std::strcmp(llama_vocab_get_text(h->vocab, i), "</s>") == 0) h->eos = i;
  }
  const Tokens mark = h->Tokenize("\uEE00");
  h->reading_mark = mark.size() == 1 ? mark[0] : LLAMA_TOKEN_NULL;
  h->batch = llama_batch_init(kContext, 0, 1);
  h->model = std::move(model);
  h->context = std::move(context);
  llama_set_abort_callback(h->context.get(), [](void* h) { return static_cast<KanaeZenz*>(h)->Stopped(); }, h);
  return h;
}

void kanae_zenz_close(KanaeZenz* h) { delete h; }

int kanae_zenz_read(KanaeZenz* h, const char* prompt, const char* prefix, const char* text, float* gaps,
                    KanaeZenzLimit limit) {
  h->Begin(limit);
  Tokens tokens = h->Prompt(prompt);
  const size_t prompt_size = tokens.size();
  const Tokens before = h->Tokenize(Normalize(prefix));
  tokens.insert(tokens.end(), before.begin(), before.end());
  const size_t start = tokens.size();
  const std::string body = text;
  // 整えると長さが変わる字があると、どの字の値か決められない
  if (Normalize(body) != body) return 0;
  const Tokens rest = h->Tokenize(body);
  tokens.insert(tokens.end(), rest.begin(), rest.end());
  if (start == 0 || !h->Load(tokens, start - 1, prompt_size)) return 0;
  std::fill(gaps, gaps + body.size() + 1, 0.f);
  const int first = h->batch.n_tokens - static_cast<int>(rest.size()) - 1;
  size_t at = 0;
  for (size_t i = 0; i < rest.size(); ++i) {
    // 語彙にない字は、いくつかの字に分かれる。大きいほうを、その字の値にする
    size_t head = at;
    while (head > 0 && (body[head] & 0xC0) == 0x80) --head;
    gaps[head] = std::max(gaps[head], h->Gap(h->Logits(first + i), rest[i]));
    at += h->Piece(rest[i]).size();
    if (at > body.size()) return 0;
  }
  if (at != body.size()) return 0;
  gaps[body.size()] = h->Gap(h->Logits(first + rest.size()), h->eos);
  return 1;
}

int kanae_zenz_score(KanaeZenz* h, const char* prompt, const char* prefix, const char* candidates, size_t count,
                     int ends, float* scores, KanaeZenzLimit limit) {
  h->Begin(limit);
  if (count == 0 || count > kMaxCandidates) return 0;
  Tokens tokens = h->Prompt(prompt);
  const size_t prompt_size = tokens.size();
  const Tokens before = h->Tokenize(Normalize(prefix));
  tokens.insert(tokens.end(), before.begin(), before.end());

  std::vector<Tokens> all;
  const std::string text = candidates;
  for (size_t at = 0; at <= text.size();) {
    const size_t end = std::min(text.find('\x1F', at), text.size());
    all.push_back(h->Tokenize(Normalize(text.substr(at, end - at))));
    if (all.back().empty()) return 0;
    at = end + 1;
  }
  size_t total = tokens.size();
  for (const Tokens& c : all) total += c.size();
  if (all.size() != count || tokens.empty() || total >= kContext) return 0;

  if (!h->Load(tokens, tokens.size() - 1, prompt_size)) return 0;
  const float* first = h->Logits(h->batch.n_tokens - 1);
  for (size_t i = 0; i < count; ++i) scores[i] = h->LogProbability(first, all[i][0]);

  // 共通の部分は系列 0 のものを借り、候補ごとの続きだけを 1 回にまとめて計算する
  h->batch.n_tokens = 0;
  std::vector<int> heads(count);
  for (size_t i = 0; i < count; ++i) {
    const Tokens& c = all[i];
    heads[i] = h->batch.n_tokens;
    llama_memory_seq_cp(h->Memory(), 0, i + 1, -1, -1);
    const size_t needed = ends ? c.size() : c.size() - 1;
    for (size_t k = 0; k < needed; ++k) h->Add(c[k], tokens.size() + k, i + 1, true);
  }
  if (!h->Decode()) return h->Fail();
  for (size_t i = 0; i < count; ++i) {
    const Tokens& c = all[i];
    for (size_t k = 1; k < c.size(); ++k) scores[i] += h->LogProbability(h->Logits(heads[i] + k - 1), c[k]);
    if (ends) scores[i] += h->LogProbability(h->Logits(heads[i] + c.size() - 1), h->eos);
    llama_memory_seq_rm(h->Memory(), i + 1, -1, -1);
  }
  return 1;
}

int kanae_zenz_write(KanaeZenz* h, const char* prompt, char* out, size_t size, KanaeZenzLimit limit) {
  h->Begin(limit);
  Tokens tokens = h->Prompt(prompt);
  const size_t prompt_size = tokens.size();
  std::string text;
  while (!tokens.empty() && h->Load(tokens, tokens.size() - 1, prompt_size)) {
    const float* logits = h->Logits(h->batch.n_tokens - 1);
    const llama_token next = std::max_element(logits, logits + h->n_vocab) - logits;
    if (next == h->eos) {
      if (text.size() >= size) return 0;
      std::copy_n(text.c_str(), text.size() + 1, out);
      return 1;
    }
    text += h->Piece(next);
    tokens.push_back(next);
  }
  return 0;
}
