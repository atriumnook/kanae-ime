//! Mozc だけのときと、AI変換で選び直したときの、変換の良さと速さを比べる。
//!
//! 使い方: cargo run --release --example zenz_bench -- <libkanae_mozc.so> <libkanae_zenz.so> <モデル> <evaluation_items.json> <文の一覧.tsv>
//!
//! 問題は AJIMEE-Bench(https://github.com/azooKey/AJIMEE-Bench)。文全体が正解のどれかと同じなら当たりと数える。
//! 文の一覧は、1行に「前の文、読み」をタブで区切ったもの。どう変わるかを出すだけで、採点はしない。
//! 速さは動かした機械のもので、端末のものではない。

use std::time::{Duration, Instant};

use kanae_core::{InputSession, Zenz};
use serde::Deserialize;

const MARGINS: [f32; 5] = [0.0, 0.5, 1.0, 2.0, 3.0];
/// 変わった文を1つずつ出す差。本体と同じ値
const SHOWN: f32 = 1.0;
const NO_LIMIT_MS: u32 = 60_000;

#[derive(Deserialize)]
struct Item {
    context_text: String,
    input: String,
    expected_output: Vec<String>,
}

impl Item {
    fn is_right(&self, output: &str) -> bool {
        self.expected_output.iter().any(|e| e == output)
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [mozc, library, model, items, examples] = args.try_into().map_err(|_| "引数は5つ")?;
    let items: Vec<Item> = serde_json::from_str(&std::fs::read_to_string(items)?)?;
    let profile = std::env::temp_dir().join(format!("kanae-bench-{}", std::process::id()));
    std::fs::create_dir_all(&profile)?;
    let session = InputSession::with_mozc(mozc, profile.to_string_lossy().into())?;
    session.set_private(true);
    let start = Instant::now();
    let zenz = Zenz::new(library.clone(), library, model)?;
    println!("モデルの読み込み: {} ms", start.elapsed().as_millis());

    let convert = |input: &str| {
        session.reset();
        for c in input.chars() {
            session.input_kana(to_hiragana(c).into());
        }
        (session.next_candidate().composing, session.draft())
    };
    // 濁点や小さい字を省いた読みでも引くと、打ったとおりの読みの変換がどれだけ変わるか。以降は、本体と同じく引く
    let strict: Vec<String> = items.iter().map(|i| convert(&i.input).0).collect();
    session.set_loose(true);
    let baseline: Vec<_> = items.iter().map(|i| convert(&i.input)).collect();
    let right = |outputs: &[String]| {
        let right = items.iter().zip(outputs).filter(|(i, o)| i.is_right(o));
        right.count()
    };
    let mozc: Vec<String> = baseline.iter().map(|(o, _)| o.clone()).collect();
    println!(
        "省略を引かない Mozc だけ: {} / {}",
        right(&strict),
        items.len()
    );
    println!("Mozc だけ: {} / {}", right(&mozc), items.len());

    for with_context in [true, false] {
        let context = |item: &Item| match with_context {
            true => item.context_text.clone(),
            false => String::new(),
        };
        println!(
            "\n前の文を{}",
            if with_context {
                "渡す"
            } else {
                "渡さない"
            }
        );
        for margin in MARGINS {
            let mut times = Vec::new();
            let mut outputs = Vec::new();
            for (item, (output, draft)) in items.iter().zip(&baseline) {
                let start = Instant::now();
                outputs.push(match draft {
                    Some(d) => zenz
                        .refine_with(d, &context(item), NO_LIMIT_MS, margin)
                        .concat(),
                    None => output.clone(),
                });
                times.push(start.elapsed());
            }
            let pairs = || items.iter().zip(mozc.iter().zip(&outputs));
            let better = pairs().filter(|(i, (m, z))| !i.is_right(m) && i.is_right(z));
            let worse = pairs().filter(|(i, (m, z))| i.is_right(m) && !i.is_right(z));
            println!(
                "差 {margin}: {} / {}(良くなった {}、悪くなった {})  {}",
                right(&outputs),
                items.len(),
                better.count(),
                worse.count(),
                summary(times),
            );
            if with_context && margin == SHOWN {
                for (item, (m, z)) in pairs().filter(|(_, (m, z))| m != z) {
                    let mark = |o: &str| if item.is_right(o) { "○" } else { "×" };
                    println!("    {}{m} → {}{z}", mark(m), mark(z));
                }
            }
        }
        let start = Instant::now();
        let write = |i: &Item| zenz.write(&i.input, &context(i)).unwrap_or_default();
        let written: Vec<_> = items.iter().map(write).collect();
        println!(
            "モデルだけで書いたとき: {} / {}  1文 {} ms",
            right(&written),
            items.len(),
            start.elapsed().as_millis() / items.len() as u128,
        );
    }

    println!("\n文の一覧");
    for line in std::fs::read_to_string(examples)?.lines() {
        let (context, reading) = line.split_once('\t').ok_or("タブがない")?;
        let (before, draft) = convert(reading);
        let start = Instant::now();
        let after = match draft {
            Some(d) => zenz.refine(d, context.into(), NO_LIMIT_MS).concat(),
            None => before.clone(),
        };
        let ms = start.elapsed().as_millis();
        let mark = if before == after { "  " } else { "→" };
        println!("{mark} {context}|{before}|{after}  {ms} ms");
    }
    Ok(())
}

fn to_hiragana(c: char) -> char {
    match c {
        'ァ'..='ヶ' => char::from_u32(c as u32 - 0x60).unwrap_or(c),
        _ => c,
    }
}

fn summary(mut times: Vec<Duration>) -> String {
    times.sort();
    let at = |percent: usize| times[(times.len() - 1) * percent / 100].as_millis();
    format!("半分は {} ms、95% は {} ms まで", at(50), at(95))
}
