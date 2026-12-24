package app.kanae.bridge

import app.kanae.bridge.ffi.InputSession
import app.kanae.bridge.ffi.LanguageGuess
import app.kanae.bridge.ffi.SessionUpdate

/** Rust の `kanae-core` を UniFFI 経由で呼ぶ実装。 */
class RustInputEngine(private val session: InputSession = InputSession()) : InputEngine {
    override fun inputKana(kana: String) = session.inputKana(kana).toState()
    override fun inputAscii(text: String) = session.inputAscii(text).toState()
    override fun toggleModifier() = session.toggleModifier().toState()
    override fun backspace() = session.backspace().toState()
    override fun nextCandidate() = session.nextCandidate().toState()
    override fun commitCandidate(index: Int) = session.commitCandidate(index.toUInt()).toState()
    override fun commit() = session.commit().toState()
    override fun reset() = session.reset().toState()
    override fun close() = session.destroy()
}

private fun SessionUpdate.toState() = EngineState(
    committed = committed,
    composing = composing,
    candidates = candidates.map { it.surface },
    selected = selected?.toInt(),
    language = when (language) {
        LanguageGuess.JAPANESE -> Language.JAPANESE
        LanguageGuess.ENGLISH -> Language.ENGLISH
        LanguageGuess.UNDECIDED -> Language.UNDECIDED
    },
)
