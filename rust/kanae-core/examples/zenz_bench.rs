//! Mozc だけのときと、Zenz で選び直したときの、変換の良さと速さを比べる。
//!
//! 使い方: cargo run --release --example zenz_bench -- <libkanae_mozc.so> <libkanae_zenz.so> <モデル> <evaluation_items.json>
//!
//! 問題は AJIMEE-Bench(https://github.com/azooKey/AJIMEE-Bench)。文全体が正解のどれかと同じなら当たりと数える。
//! 速さは動かした機械のもので、端末のものではない。端末では、設定の「Zenzを試す」で測る。

use std::time::{Duration, Instant};

use kanae_core::{InputSession, Zenz};
use serde::Deserialize;

const MARGINS: [f32; 6] = [0.0, 0.25, 0.5, 1.0, 2.0, 4.0];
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
    let [mozc, library, model, items] = args.try_into().map_err(|_| "引数は4つ")?;
    let items: Vec<Item> = serde_json::from_str(&std::fs::read_to_string(items)?)?;
    let profile = std::env::temp_dir().join(format!("kanae-bench-{}", std::process::id()));
    std::fs::create_dir_all(&profile)?;
    let session = InputSession::with_mozc(mozc, profile.to_string_lossy().into())?;
    session.set_private(true);
    let start = Instant::now();
    let zenz = Zenz::new(library.clone(), library, model)?;
    println!("モデルの読み込み: {} ms", start.elapsed().as_millis());

    let convert = |item: &Item| {
        session.reset();
        for c in item.input.chars() {
            session.input_kana(to_hiragana(c).into());
        }
        (session.next_candidate().composing, session.draft())
    };
    let baseline: Vec<_> = items.iter().map(convert).collect();
    let right = |outputs: &[String]| {
        let right = items.iter().zip(outputs).filter(|(i, o)| i.is_right(o));
        right.count()
    };
    let mozc: Vec<String> = baseline.iter().map(|(o, _)| o.clone()).collect();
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
            if with_context && margin == 0.5 {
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
            "Zenz だけで書いたとき: {} / {}  1文 {} ms",
            right(&written),
            items.len(),
            start.elapsed().as_millis() / items.len() as u128,
        );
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
