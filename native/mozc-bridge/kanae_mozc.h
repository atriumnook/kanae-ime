// Mozc の変換エンジンを、C の関数だけで使うための薄い窓口。
// 文字列はすべて UTF-8。同じハンドルを2つのスレッドから同時に使わないこと。
//
// 変換結果の書式: 文節を 0x1E、文節の中の項目を 0x1F で区切る。
// 各文節の最初の項目は読み。続く項目は候補で、「種類1文字 + 番号 + 0x1D + 表記」。
//   種類: C=変換, P=予測(読みより長い語), S=もしかして(読みや綴りの訂正と、濁点や小さい字の補い),
//         H=ひらがな, K=カタカナ
//   小文字の c, p, s は、学習した内容から出たもの
#ifndef KANAE_MOZC_H_
#define KANAE_MOZC_H_

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct KanaeMozc KanaeMozc;

// 境界の形を変えたら上げる。呼ぶ側は一致しなければ使わない。
#define KANAE_MOZC_ABI 4
uint32_t kanae_mozc_abi(void);

// 学習した内容は profile_dir だけに置く。失敗したら NULL。
KanaeMozc* kanae_mozc_open(const char* profile_dir);
void kanae_mozc_close(KanaeMozc* h);
// 辞書データの版。返り値はハンドルが生きている間だけ有効。
const char* kanae_mozc_data_version(KanaeMozc* h);

// 0 以外にすると、学習の記録も、学習した内容の利用もしない。
void kanae_mozc_set_private(KanaeMozc* h, int is_private);
// 0 以外にすると、濁点、半濁点、小さい字を省いた読みでも引く(「かつこう」で「学校」)。その候補の種類は S
void kanae_mozc_set_loose(KanaeMozc* h, int is_loose);

// 文節に分けて変換する。sizes は先頭からの各文節の文字数で、count が 0 なら自動で分ける。
// 返り値は kanae_mozc_free で解放する。変換できなければ NULL。
char* kanae_mozc_convert(KanaeMozc* h, const char* reading, const uint8_t* sizes, size_t count);
// 読み全体の候補と、続きの予測。文節は必ず1つ。
char* kanae_mozc_predict(KanaeMozc* h, const char* reading);
void kanae_mozc_free(char* result);

// 確定。直前の convert / predict の結果から選んだ番号を渡す。学習し、次の変換の前後関係に使う。
// 直前の結果と合わなければ何もせず 0 を返す。
int kanae_mozc_commit_conversion(KanaeMozc* h, const int32_t* ids, size_t count);
int kanae_mozc_commit_prediction(KanaeMozc* h, int32_t id);
// 変換エンジンの候補によらずに確定した文字列を伝える。学習し、次の変換の前後関係に使う。
// continues が 0 以外なら、直前の確定と合わせて1回の確定とみなす。
void kanae_mozc_commit_text(KanaeMozc* h, const char* reading, const char* text, int continues);
// 直前の1回の確定で学習した内容を取り消し、前後関係を忘れる。取り消した件数を返す。
int kanae_mozc_undo_learning(KanaeMozc* h);
// 直前の convert / predict の結果にある、この表記の候補を学習した内容から消す。消すものがなければ 0。
int kanae_mozc_forget(KanaeMozc* h, const char* reading, const char* text);

// 前後関係を忘れる(カーソルが動いた、欄が替わったなど)。学習した内容は残る。
void kanae_mozc_reset_context(KanaeMozc* h);
// 登録した単語をまるごと入れ替える。単語を 0x1E、「読み、表記、品詞の名前」を 0x1F で区切る。
// 知らない品詞は名詞として扱う。受け付けた件数を返す。ディスクには書かないので、開くたびに渡すこと。
int kanae_mozc_set_words(KanaeMozc* h, const char* words);
// 漢字かな交じりの文字列の読み。わからなければ NULL。返り値は kanae_mozc_free で解放する。
char* kanae_mozc_reading(KanaeMozc* h, const char* text);

// 学習した内容をディスクへ書く。
void kanae_mozc_sync(KanaeMozc* h);
// 学習した内容をすべて消す。
void kanae_mozc_clear_history(KanaeMozc* h);

#ifdef __cplusplus
}
#endif
#endif  // KANAE_MOZC_H_
