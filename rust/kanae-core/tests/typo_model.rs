//! ローマ字を打ち間違えながら、でたらめな順で操作しても崩れないことを1手ごとに見る。
//!
//! 漢字をどう選ぶかは決めない。見ている文字が勝手に消えたり、替わったりしないことを確かめる。

use kanae_core::{InputSession, LanguageGuess, LiveSettings, Phase, SessionUpdate};

const DICT: &str = r#"{"entries":[
  {"reading":"きょう","surfaces":["今日","京"]},
  {"reading":"てんき","surfaces":["天気","転機"]},
  {"reading":"か","surfaces":["蚊"]}
]}"#;

/// 正しい綴り、打ち間違い、英単語、記号。1打ずつ送る
const PIECES: &[&str] = &[
    "kyou", "ha", "tenki", "desu", "gakkou", "nn", "shi", "-", ",", ".", "tenkdesu", "kyuo", "k",
    "s", "q", "l", "x", "n", "t", "tst", "hello", "the", "android", "Git", "ra-men", "2", "10ji",
    "sushi", ".com", "'s",
];

/// 再現できるように、種から決まる乱数
struct Random(u64);

/// 直した所を元に戻すと落ちる数。増やすほど珍しい順番も試せる
const SEEDS: u64 = 1500;

impl Random {
    fn below(&mut self, n: usize) -> usize {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 % n as u64) as usize
    }
}

struct Run {
    session: InputSession,
    last: SessionUpdate,
    done: Vec<String>,
}

/// 変換を読みに戻したときに見えるはずの文字
fn reading(u: &SessionUpdate) -> &str {
    if u.phase == Phase::Typing {
        &u.composing
    } else {
        &u.reading
    }
}

/// 変換すると、末尾の n は「ん」になる
fn same_reading(a: &SessionUpdate, b: &SessionUpdate) -> bool {
    let settled = |u| match reading(u).strip_suffix('n') {
        Some(head) => format!("{head}ん"),
        None => reading(u).to_string(),
    };
    settled(a) == settled(b)
}

fn without_tail_letters(text: &str) -> &str {
    text.trim_end_matches(|c: char| c.is_ascii_alphabetic())
}

impl Run {
    fn new() -> Self {
        let session = InputSession::from_json(DICT.into()).unwrap();
        session.set_live(LiveSettings {
            enabled: true,
            delay_ms: 250,
            min_chars: 1,
        });
        let last = session.commit();
        Self {
            session,
            last,
            done: Vec::new(),
        }
    }

    fn check(&self, ok: bool, what: &str, now: &SessionUpdate) {
        assert!(
            ok,
            "{what}\n操作 {:?}\n前 {:?} {:?}\n後 {:?} {:?} 確定 {:?}",
            self.done,
            self.last.composing,
            self.last.language,
            now.composing,
            now.language,
            now.committed
        );
    }

    fn type_key(&mut self, c: char) {
        self.done.push(c.into());
        let was_converting = self.last.phase == Phase::Converting;
        let now = self.session.input_ascii(c.into());
        self.check(!reading(&now).is_empty(), "打ったのに空", &now);
        if was_converting {
            self.check(
                now.committed == self.last.composing,
                "見えていたとおりに確定しない",
                &now,
            );
        } else {
            self.check(now.committed.is_empty(), "打っただけで確定した", &now);
            let both = [self.last.language, now.language];
            if !both.contains(&LanguageGuess::English) {
                let kept = without_tail_letters(reading(&self.last));
                self.check(
                    reading(&now).starts_with(kept),
                    "打ったら前の字が変わった",
                    &now,
                );
            }
        }
        self.last = now;
    }

    fn backspace(&mut self) {
        self.done.push("<".into());
        let now = self.session.backspace();
        self.check(now.committed.is_empty(), "消しただけで確定した", &now);
        let before = reading(&self.last);
        if self.last.phase == Phase::Converting {
            // 英語の読みは、かなに直したもの。画面には綴りが出る
            let is_english = self.last.language == LanguageGuess::English;
            self.check(
                is_english || same_reading(&now, &self.last),
                "読みに戻らない",
                &now,
            );
        } else if self.last.language == now.language && now.language != LanguageGuess::English {
            let mut expected = before.to_string();
            expected.pop();
            let now_shown = reading(&now);
            // 打ちかけの「っt」「んk」から t や k を消すと、その前の「t」「n」も打ちかけに戻る
            let reopened = expected.strip_suffix(['っ', 'ん']).is_some_and(|head| {
                let tail = now_shown.strip_prefix(head);
                tail.is_some_and(|t| t.len() == 1 && t.as_bytes()[0].is_ascii_alphabetic())
            });
            self.check(
                now_shown == expected || reopened,
                "見えている最後の1文字だけを消していない",
                &now,
            );
        } else {
            self.check(
                now.composing.chars().count() < before.chars().count()
                    || self.last.language != now.language,
                "消しても減らない",
                &now,
            );
        }
        self.last = now;
    }

    fn commit(&mut self) {
        self.done.push("確定".into());
        let was = self.last.clone();
        let now = self.session.commit();
        self.check(now.composing.is_empty(), "確定しても残った", &now);
        // 末尾の n だけは「ん」になる
        let same = now.committed == was.composing
            || was.composing.strip_suffix('n').map(|s| format!("{s}ん"))
                == Some(now.committed.clone());
        self.check(same, "見えていたとおりに確定しない", &now);
        self.last = now;
        if was.composing.is_empty() {
            return;
        }
        if self.session_random_undo(&was) {
            return;
        }
        // 読めない英字が残っていたら、学習していない
        let is_mistyped = was.language != LanguageGuess::English
            && reading(&was)
                .trim_end_matches('n')
                .contains(|c: char| c.is_ascii_alphabetic());
        let learned = self.session.undo_learning();
        assert!(
            !(is_mistyped && learned),
            "打ち間違いを学習した: {:?} {:?}",
            self.done,
            reading(&was)
        );
    }

    /// 3回に1回は、確定を取り消して元に戻ることを見る
    fn session_random_undo(&mut self, was: &SessionUpdate) -> bool {
        if !self.done.len().is_multiple_of(3) {
            return false;
        }
        self.done.push("取り消し".into());
        let now = self.session.undo_commit().expect("取り消せない");
        self.check(
            reading(&now) == reading(was),
            "取り消しても元の読みに戻らない",
            &now,
        );
        self.check(
            now.language == was.language,
            "取り消したら言語が変わった",
            &now,
        );
        self.last = now;
        true
    }

    fn step(&mut self, random: &mut Random) {
        match random.below(14) {
            0..=5 => {
                for c in PIECES[random.below(PIECES.len())].chars() {
                    self.type_key(c);
                }
            }
            6 | 7 => self.backspace(),
            8 => {
                self.done.push("待つ".into());
                if self.last.live_after_ms.is_some() {
                    let now = self.session.convert_live();
                    self.check(
                        reading(&now) == reading(&self.last),
                        "待ったら読みが変わった",
                        &now,
                    );
                    self.last = now;
                }
            }
            9 => {
                self.done.push("空白".into());
                let was_empty = self.last.composing.is_empty();
                let now = self.session.next_candidate();
                self.check(
                    was_empty || now.phase == Phase::Converting,
                    "変換が始まらない",
                    &now,
                );
                self.last = now;
            }
            10 => {
                self.done.push("読みに戻す".into());
                if self.last.phase != Phase::Typing {
                    let now = self.session.cancel();
                    let is_english = self.last.language == LanguageGuess::English;
                    let same = is_english || same_reading(&now, &self.last);
                    self.check(same, "読みに戻らない", &now);
                    self.last = now;
                }
            }
            11 => {
                self.done.push("候補".into());
                if let Some(first) = self.last.candidates.first().cloned()
                    && self.last.phase != Phase::Converting
                {
                    let now = self.session.choose_candidate(0);
                    self.check(now.committed == first.surface, "選んだ候補と違う", &now);
                    self.last = now;
                }
            }
            12 => {
                // フリックや゛゜小で足した字は、打ち間違いの後ろにそのまま続く
                self.done.push("は".into());
                let was_converting = self.last.phase == Phase::Converting;
                let now = self.session.input_kana("は".into());
                self.check(reading(&now).ends_with('は'), "かなが後ろに付かない", &now);
                self.check(
                    was_converting != now.committed.is_empty(),
                    "確定のしかたが違う",
                    &now,
                );
                self.last = now;
                let now = self.session.toggle_modifier();
                self.check(reading(&now).ends_with('ば'), "濁点が付かない", &now);
                self.last = now;
            }
            _ => self.commit(),
        }
    }
}

#[test]
fn nothing_visible_changes_by_itself() {
    let play = |seed: u64| {
        let mut random = Random(0x9E37_79B9_7F4A_7C15 ^ seed);
        let mut run = Run::new();
        for _ in 0..25 {
            run.step(&mut random);
        }
    };
    let failure = |seed| {
        let text = std::panic::catch_unwind(|| play(seed)).err()?;
        let text = text.downcast_ref::<String>().cloned();
        Some(text.unwrap_or_else(|| "ほかの panic".into()))
    };
    let mut failures: Vec<String> = std::thread::scope(|scope| {
        let part = |n| move || (n..SEEDS).step_by(4).filter_map(failure).collect();
        let parts = [1, 2, 3, 4].map(|n| scope.spawn(part(n)));
        let join = |t: std::thread::ScopedJoinHandle<Vec<String>>| t.join().unwrap();
        parts.into_iter().flat_map(join).collect()
    });
    failures.sort_by_key(String::len);
    let shown: Vec<_> = failures.iter().take(5).cloned().collect();
    assert!(
        failures.is_empty(),
        "{}件\n{}",
        failures.len(),
        shown.join("\n\n")
    );
}
