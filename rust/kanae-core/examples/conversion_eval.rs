//! 変換の正しさを、公開の問題集で測る。進め方は docs/EVAL.md。
//!
//! 使い方: cargo run --release --example conversion_eval -- <libkanae_mozc.so> <libkanae_zenz.so> <モデル> <問題.json> <結果.tsv>
//!
//! 問題は tools/conversion-eval.py fetch で作る。文全体が正解のどれかと同じなら当たりと数える。
//! KANAE_TUNE=1 なら、調整用の問題だけで、候補を替えるのに要る差を比べる。確認用の成績は見せない。

use std::fmt::Write;
use std::time::Instant;

use kanae_core::{InputSession, Zenz};
use serde::Deserialize;

const MARGINS: [f32; 6] = [0.0, 0.5, 1.0, 1.5, 2.0, 3.0];
const NO_LIMIT_MS: u32 = 600_000;

#[derive(Deserialize)]
struct Item {
    set: String,
    id: String,
    context: String,
    input: String,
    expected: Vec<String>,
}

impl Item {
    fn is_right(&self, output: &str) -> bool {
        self.expected.iter().any(|e| e == output)
    }

    /// 同じ読みの問題は、前の文が違っても同じ側に入れる(FNV-1a)
    fn is_for_tuning(&self) -> bool {
        let hash = self.input.bytes().fold(0xcbf2_9ce4_8422_2325_u64, |h, b| {
            (h ^ u64::from(b)).wrapping_mul(0x100_0000_01b3)
        });
        (hash >> 32).is_multiple_of(2)
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [mozc, library, model, items, result] = args.try_into().map_err(|_| "引数は5つ")?;
    let tuning = std::env::var("KANAE_TUNE").is_ok_and(|v| v == "1");
    let mut items: Vec<Item> = serde_json::from_str(&std::fs::read_to_string(items)?)?;
    items.retain(|i| !tuning || i.is_for_tuning());
    let profile = std::env::temp_dir().join(format!("kanae-eval-{}", std::process::id()));
    std::fs::create_dir_all(&profile)?;
    // 設定は、アプリの初めの値と同じ。学習は、問題の順番で結果が変わるのでしない
    let session = InputSession::with_mozc(mozc, profile.to_string_lossy().into())?;
    session.set_private(true);
    session.set_loose(true);
    let zenz = Zenz::new(library.clone(), library, model)?;

    let margins = if tuning { &MARGINS[..] } else { &[] };
    let mut right = vec![0; margins.len()];
    let mut out = String::from("問題集\t番号\t側\tMozc\tAI変換\t出た文\n");
    let start = Instant::now();
    for item in &items {
        session.reset();
        for c in item.input.chars() {
            session.input_kana(to_hiragana(c).into());
        }
        let mozc = session.next_candidate().composing;
        let draft = session.draft();
        for (count, margin) in right.iter_mut().zip(margins) {
            let output = draft.as_ref().map_or_else(
                || mozc.clone(),
                |d| {
                    zenz.refine_with(d, &item.context, NO_LIMIT_MS, *margin)
                        .concat()
                },
            );
            *count += usize::from(item.is_right(&output));
        }
        let output = match draft {
            Some(d) => zenz.refine(d, item.context.clone(), NO_LIMIT_MS).concat(),
            None => mozc.clone(),
        };
        writeln!(
            out,
            "{}\t{}\t{}\t{}\t{}\t{output}",
            item.set,
            item.id,
            if item.is_for_tuning() {
                "調整用"
            } else {
                "確認用"
            },
            u8::from(item.is_right(&mozc)),
            u8::from(item.is_right(&output)),
        )?;
    }
    println!("{}問、{}秒", items.len(), start.elapsed().as_secs());
    for (margin, count) in margins.iter().zip(right) {
        println!("差 {margin}: {count} / {}", items.len());
    }
    std::fs::write(result, out)?;
    Ok(())
}

fn to_hiragana(c: char) -> char {
    match c {
        'ァ'..='ヶ' => char::from_u32(c as u32 - 0x60).unwrap_or(c),
        _ => c,
    }
}
