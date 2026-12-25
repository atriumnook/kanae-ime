// モデルの中身と、プロンプトの形ごとの答えを見る。調べ終わったら消す。
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
#include "llama.h"

static std::string Piece(const llama_vocab* v, llama_token t) {
  char b[256];
  const int n = llama_token_to_piece(v, t, b, sizeof b, 0, true);
  return std::string(b, std::max(n, 0));
}

int main(int argc, char** argv) {
  for (const char* pre : {"gpt-2", "default"}) {
    llama_model_kv_override o[2] = {};
    o[0].tag = LLAMA_KV_OVERRIDE_TYPE_STR;
    std::strcpy(o[0].key, "tokenizer.ggml.pre");
    std::strcpy(o[0].val_str, pre);
    llama_model_params mp = llama_model_default_params();
    mp.kv_overrides = o;
    llama_model* m = llama_model_load_from_file(argv[1], mp);
    const llama_vocab* v = llama_model_get_vocab(m);
    printf("==== pre=%s\n", pre);
    for (int i = 0; i < llama_model_meta_count(m); ++i) {
      char k[256], x[512];
      llama_model_meta_key_by_index(m, i, k, sizeof k);
      llama_model_meta_val_str_by_index(m, i, x, sizeof x);
      printf("%s = %.200s\n", k, x);
    }
    printf("n=%d bos=%d eos=%d add_bos=%d add_eos=%d\n", llama_vocab_n_tokens(v), llama_vocab_bos(v), llama_vocab_eos(v),
           llama_vocab_get_add_bos(v), llama_vocab_get_add_eos(v));
    for (int i = 0; i < 12; ++i) printf("%d:%s ", i, llama_vocab_get_text(v, i));
    for (int i = llama_vocab_n_tokens(v) - 8; i < llama_vocab_n_tokens(v); ++i) printf("%d:%s ", i, llama_vocab_get_text(v, i));
    printf("\n");
    const std::string I = "\uEE00", O = "\uEE01", C = "\uEE02";
    const std::string ctx = "熱があるときは、この薬が", in = "ヨクキク", in2 = "キョウハイイテンキデスネ";
    for (const std::string& p : {I + in2 + O, I + in + O, C + ctx + I + in + O, I + in + C + ctx + O}) {
      for (bool bos : {false, true}) {
        std::vector<llama_token> t(512);
        t.resize(std::max(0, llama_tokenize(v, p.data(), p.size(), t.data(), t.size(), false, true)));
        if (bos) t.insert(t.begin(), llama_vocab_bos(v));
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = 512;
        cp.n_threads = cp.n_threads_batch = 4;
        llama_context* c = llama_init_from_model(m, cp);
        printf("[bos=%d]", bos);
        for (llama_token x : t) printf(" %d", x);
        llama_decode(c, llama_batch_get_one(t.data(), t.size()));
        printf("\n   =>");
        for (int i = 0; i < 24; ++i) {
          const float* l = llama_get_logits_ith(c, -1);
          llama_token n = std::max_element(l, l + llama_vocab_n_tokens(v)) - l;
          printf(" %d:%s", n, Piece(v, n).c_str());
          if (llama_vocab_is_eog(v, n)) break;
          llama_decode(c, llama_batch_get_one(&n, 1));
        }
        printf("\n");
        llama_free(c);
      }
    }
    llama_model_free(m);
  }
}
