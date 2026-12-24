package app.kanae.bridge

/**
 * 変換エンジンの抽象。UI と IME 本体はこの interface だけを見る。
 * Phase 2 で Mozc を入れるときも、ここは変えずに実装を差し替える。
 */
interface InputEngine : AutoCloseable {
    fun inputKana(kana: String): EngineState
    fun inputAscii(text: String): EngineState
    fun toggleModifier(): EngineState
    fun backspace(): EngineState
    fun nextCandidate(): EngineState
    fun commitCandidate(index: Int): EngineState
    fun commit(): EngineState
    fun reset(): EngineState
}

enum class Language { JAPANESE, ENGLISH, UNDECIDED }

/** 1回の操作の結果。[committed] はこの操作で確定した分だけを持つ。 */
data class EngineState(
    val committed: String = "",
    val composing: String = "",
    val candidates: List<String> = emptyList(),
    val selected: Int? = null,
    val language: Language = Language.UNDECIDED,
)
