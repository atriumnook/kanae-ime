// かな漢字変換用の言語モデルを、llama.cpp の CPU の計算で動かす薄い窓口。
// 文字列はすべて NUL で終わる UTF-8。同じハンドルを2つのスレッドから同時に使わないこと。
#ifndef KANAE_ZENZ_H_
#define KANAE_ZENZ_H_

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct KanaeZenz KanaeZenz;

// 境界の形を変えたら上げる。呼ぶ側は一致しなければ使わない。
#define KANAE_ZENZ_ABI 2
uint32_t kanae_zenz_abi(void);

// model は GGUF のファイル。threads が 0 以下なら、速いコアの数から決める。読めなければ NULL。
KanaeZenz* kanae_zenz_open(const char* model, int threads);
void kanae_zenz_close(KanaeZenz* h);

// 計算をやめる条件。どちらかに当たったら、呼んだ関数は 0 を返す。
typedef struct KanaeZenzLimit {
  int32_t ms;
  // ほかのスレッドが 0 以外を書いたら、すぐやめる。NULL でもよい。
  const int32_t* stop;
} KanaeZenzLimit;

// 次の3つは、できたら 1、やめたか、長すぎて入らなければ 0 を返す。
// 前に呼んだときと同じ先頭の分は、計算を省く。

// prompt と prefix の続きを text として読み、各文字について「モデルが一番ありそうと思う字」との対数確率の差を書く。
// 差が 0 なら、モデルも同じ字を選ぶ。gaps は text のバイト数 + 1 個で、字の先頭のバイトの位置に値を、
// それ以外に 0 を置く。最後の 1 個は、そこで文が終わることについての差。
int kanae_zenz_read(KanaeZenz* h, const char* prompt, const char* prefix, const char* text, float* gaps,
                    KanaeZenzLimit limit);

// prompt の続きが prefix のとき、その次に各候補が来る対数確率を書く。
// candidates は count 個(8 個まで)を 0x1F で区切る。ends が 0 以外なら、候補のあとで文が終わることも含める。
int kanae_zenz_score(KanaeZenz* h, const char* prompt, const char* prefix, const char* candidates, size_t count,
                     int ends, float* scores, KanaeZenzLimit limit);

// prompt の続きを、一番ありそうな字を 1 つずつ選んで書く。変換の良さの上限を調べるときに使う。
int kanae_zenz_write(KanaeZenz* h, const char* prompt, char* out, size_t size, KanaeZenzLimit limit);

#ifdef __cplusplus
}
#endif
#endif  // KANAE_ZENZ_H_
