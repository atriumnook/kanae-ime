//! 選び直しを呼ぶだけ。何が呼ばれたかは trace.cc が書き出す。
//! 使い方: calls <libkanae_mozc.so> <trace の .so> <モデル> <items.json> <sentence|typing>
use kanae_core::{InputSession, Zenz};
use serde::Deserialize;

#[derive(Deserialize)]
struct Item {
    context_text: String,
    input: String,
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [mozc, library, model, items, kind] = args.try_into().map_err(|_| "引数は5つ")?;
    let items: Vec<Item> = serde_json::from_str(&std::fs::read_to_string(items)?)?;
    let profile = std::env::temp_dir().join(format!("kanae-calls-{}", std::process::id()));
    std::fs::create_dir_all(&profile)?;
    let session = InputSession::with_mozc(mozc, profile.to_string_lossy().into())?;
    session.set_private(true);
    session.set_loose(true);
    let zenz = Zenz::new(library.clone(), library, model)?;
    let (step, count) = if kind == "typing" { (3, 60) } else { (usize::MAX, items.len()) };
    for item in items.iter().take(count) {
        let input: Vec<char> = item.input.chars().collect();
        let mut end = step.min(input.len());
        loop {
            session.reset();
            for &c in &input[..end] {
                let c = match c {
                    'ァ'..='ヶ' => char::from_u32(c as u32 - 0x60).unwrap_or(c),
                    _ => c,
                };
                session.input_kana(c.into());
            }
            session.next_candidate();
            if let Some(draft) = session.draft() {
                zenz.refine(draft, item.context_text.clone(), 60_000);
            }
            if end == input.len() {
                break;
            }
            end = end.saturating_add(step).min(input.len());
        }
    }
    Ok(())
}
