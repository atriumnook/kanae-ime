package app.kanae.bridge

import app.kanae.bridge.ffi.CandidateKind
import app.kanae.bridge.ffi.Candidate as FfiCandidate
import app.kanae.bridge.ffi.Draft as FfiDraft
import app.kanae.bridge.ffi.ConverterKind
import app.kanae.bridge.ffi.InputSession
import app.kanae.bridge.ffi.LanguageGuess
import app.kanae.bridge.ffi.MozcException
import app.kanae.bridge.ffi.SegmentView
import app.kanae.bridge.ffi.SessionUpdate
import app.kanae.bridge.ffi.Zenz
import app.kanae.bridge.ffi.Form as FfiForm
import app.kanae.bridge.ffi.LiveSettings as FfiLiveSettings
import app.kanae.bridge.ffi.Phase as FfiPhase
import app.kanae.bridge.ffi.Phrase as FfiPhrase
import app.kanae.bridge.ffi.Pin as FfiPin
import app.kanae.bridge.ffi.UserWord as FfiUserWord

/** Rust の `kanae-core` を UniFFI 経由で呼ぶ実装。 */
class RustInputEngine(private val session: InputSession = InputSession()) : InputEngine {
    override val converter = when (session.converter()) {
        ConverterKind.BUILTIN -> Converter.BUILTIN
        ConverterKind.MOZC -> Converter.MOZC
    }

    override fun inputKana(kana: String) = session.inputKana(kana).toState()
    override fun inputAscii(text: String) = session.inputAscii(text).toState()
    override fun toggleModifier() = session.toggleModifier().toState()
    override fun backspace() = session.backspace().toState()
    override fun moveCaret(by: Int) = session.moveCaret(by).toState()
    override fun nextCandidate() = session.nextCandidate().toState()
    override fun previousCandidate() = session.previousCandidate().toState()
    override fun transliterate(form: Form) = session.transliterate(FfiForm.valueOf(form.name)).toState()
    override fun cancel() = session.cancel().toState()
    override fun focusSegment(forward: Boolean) = session.focusSegment(forward).toState()
    override fun resizeSegment(longer: Boolean) = session.resizeSegment(longer).toState()
    override fun focusSegmentAt(index: Int) = session.focusSegmentAt(index.toUInt()).toState()
    override fun moveBoundary(index: Int, size: Int) = session.moveBoundary(index.toUInt(), size.toUInt()).toState()
    override fun previewBoundary(index: Int, size: Int) = session.previewBoundary(index.toUInt(), size.toUInt()).map { it.toSegment() }
    override fun joinSegments(index: Int) = session.joinSegments(index.toUInt()).toState()
    override fun splitSegment(index: Int, at: Int) = session.splitSegment(index.toUInt(), at.toUInt()).toState()
    override fun undoSegments() = session.undoSegments().toState()
    override fun convertLive() = session.convertLive().toState()
    override fun chooseCandidate(index: Int) = session.chooseCandidate(index.toUInt()).toState()
    override fun commit() = session.commit().toState()
    override fun reset() = session.reset().toState()

    override fun draft(): Draft? = session.draft()?.let(::RustDraft)
    override fun apply(draft: Draft, surfaces: List<String>) = session.apply((draft as RustDraft).ffi, surfaces)?.toState()

    override fun reconvert(text: String) = session.reconvert(text)?.toState()
    override fun readingOf(text: String) = session.readingOf(text)
    override fun undoCommit() = session.undoCommit()?.toState()

    override fun setWords(words: List<UserWord>) =
        session.setWords(words.map { FfiUserWord(it.reading, it.surface, it.pos) }).toInt()
    override fun setPhrases(phrases: List<Phrase>) =
        session.setPhrases(phrases.filter { it.reading.isNotEmpty() }.map { FfiPhrase(it.reading, it.text) })
    override fun setPins(pins: List<Pin>) = session.setPins(pins.map { FfiPin(it.reading, it.text) }).toState()
    override fun pinOf(index: Int) = session.pinOf(index.toUInt())?.let { Pin(it.reading, it.surface) }
    override fun forgetCandidate(index: Int) = session.forgetCandidate(index.toUInt()).toState()

    override fun suggestEnglish(word: String) = session.suggestEnglish(word).map { it.toCandidate() }
    override fun setRomajiRules(rules: List<RomajiRule>) = session.setRomajiRules(rules.map { it.toFfi() })

    override fun setLive(settings: LiveSettings) = session.setLive(
        FfiLiveSettings(settings.enabled, settings.delayMs.toUInt(), settings.minChars.toUInt()),
    )
    override fun setLoose(isLoose: Boolean) = session.setLoose(isLoose)
    override fun setPrivate(isPrivate: Boolean) = session.setPrivate(isPrivate)
    override fun undoLearning() = session.undoLearning()
    override fun save() = session.save()
    override fun clearLearning() = session.clearLearning()
    override fun close() = session.destroy()

    companion object {
        /**
         * Mozc を使う。読めなければ [onFailure] に理由を渡し、組み込みの小さな辞書で続ける。
         * 文字を打てなくなるのを防ぐための代わりなので、使っていることは [converter] で画面に出す。
         */
        fun withMozc(library: String, profileDir: String, onFailure: (Exception) -> Unit): RustInputEngine = try {
            RustInputEngine(InputSession.withMozc(library, profileDir))
        } catch (e: MozcException) {
            onFailure(e)
            RustInputEngine()
        }
    }
}

private class RustDraft(val ffi: FfiDraft) : Draft {
    override fun stop() = ffi.stop()
}

/**
 * 端末の中で動く変換モデル。[fastLibrary] は新しい CPU 用で、この端末で動くならそちらを使う。
 * 作るときにモデルを読み込む。読めなければ [app.kanae.bridge.ffi.ZenzException] を投げる。
 */
class ZenzRefiner(library: String, fastLibrary: String, model: String) : Refiner {
    private val zenz = Zenz(library, fastLibrary, model)
    override fun refine(draft: Draft, context: String, limitMs: Int) = zenz.refine((draft as RustDraft).ffi, context, limitMs.toUInt())
    override fun close() = zenz.destroy()
}

private fun SessionUpdate.toState() = EngineState(
    committed = committed,
    composing = composing,
    phase = when (phase) {
        FfiPhase.TYPING -> Phase.TYPING
        FfiPhase.LIVE -> Phase.LIVE
        FfiPhase.CONVERTING -> Phase.CONVERTING
    },
    focus = focus?.let { it.start.toInt() until it.end.toInt() },
    reading = reading,
    candidates = candidates.map { it.toCandidate() },
    selected = selected?.toInt(),
    language = when (language) {
        LanguageGuess.JAPANESE -> Language.JAPANESE
        LanguageGuess.ENGLISH -> Language.ENGLISH
        LanguageGuess.UNDECIDED -> Language.UNDECIDED
    },
    liveAfterMs = liveAfterMs?.toLong(),
    isRefined = isRefined,
    segments = segments.map { it.toSegment() },
    canUndoSegments = canUndoSegments,
    caret = caret?.toInt(),
)

private fun SegmentView.toSegment() = Segment(reading, surface)

private fun FfiCandidate.toCandidate() = Candidate(surface, kind == CandidateKind.CORRECTION, isPinned, isLearned, kind == CandidateKind.PHRASE)
