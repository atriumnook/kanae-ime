package app.kanae.ime

import app.kanae.bridge.Form
import app.kanae.ui.KeyAction

/** 外付けキーボードのキーのうち、日本語入力が意味を見るもの */
enum class HardCode {
    /** 文字の出るキー。[HardKey.char] に入る */
    CHARACTER,
    SPACE, ENTER, BACKSPACE, ESCAPE, TAB, LEFT, RIGHT, UP, DOWN,
    F6, F7, F8, F9, F10,
    /** 変換 */
    HENKAN,
    /** 無変換 */
    MUHENKAN,
    /** 半角/全角や、地球儀 */
    LANGUAGE,
    /** かな */
    JAPANESE,
    /** 英数 */
    LATIN,
    OTHER,
}

data class HardKey(
    val code: HardCode,
    val char: Char? = null,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    /** Alt か、Windows や Mac の印のキー */
    val alt: Boolean = false,
    /** 選んだ配列に合わせて、[char] を刻印と違う字にした */
    val isRemapped: Boolean = false,
)

/** キーの意味を決めるときに見る、いまの様子 */
data class HardKeyContext(
    val isJapanese: Boolean = true,
    val isDirect: Boolean = false,
    val isComposing: Boolean = false,
    val isConverting: Boolean = false,
    /** 候補を送り始めていて、数字で選べる */
    val isNumbered: Boolean = false,
    val canUndoCommit: Boolean = false,
    val hasSelection: Boolean = false,
    val shiftSpace: Boolean = false,
)

sealed interface HardCommand {
    /** 画面のキーにもある操作 */
    data class Press(val action: KeyAction) : HardCommand
    data object Next : HardCommand
    data object Previous : HardCommand
    /** 番号の付いた候補を、番号で選ぶ */
    data class Pick(val number: Int) : HardCommand
    data class Rewrite(val form: Form) : HardCommand
    data object Cancel : HardCommand
    data class UseLanguage(val japanese: Boolean) : HardCommand
    /** 未確定の文字を確定してから、入力先のアプリに渡す */
    data object CommitThenPass : HardCommand
    /** 何もせず、入力先のアプリに渡す */
    data object Pass : HardCommand
}

/** 打ち方は、Windows の日本語入力に合わせる。 */
fun commandFor(key: HardKey, now: HardKeyContext): HardCommand = when {
    now.isDirect -> remapped(key) ?: HardCommand.Pass
    togglesLanguage(key, now) -> HardCommand.Press(KeyAction.ToggleLanguage)
    key.code == HardCode.JAPANESE -> HardCommand.UseLanguage(japanese = true)
    key.code == HardCode.LATIN -> HardCommand.UseLanguage(japanese = false)
    now.isComposing -> whileComposing(key, now)
    else -> whileIdle(key, now)
}

private fun togglesLanguage(key: HardKey, now: HardKeyContext) = when (key.code) {
    HardCode.LANGUAGE -> true
    HardCode.CHARACTER -> key.alt && key.char == '`'
    HardCode.SPACE -> key.ctrl || key.shift && now.shiftSpace && !now.isComposing
    else -> false
}

private fun whileIdle(key: HardKey, now: HardKeyContext): HardCommand = when {
    key.code == HardCode.HENKAN -> if (now.hasSelection) HardCommand.Press(KeyAction.Reconvert) else HardCommand.UseLanguage(japanese = true)
    key.code == HardCode.MUHENKAN -> HardCommand.UseLanguage(japanese = false)
    // 確定した直後だけ、確定の取り消しか、学習の取り消しを兼ねた削除にする
    key.code == HardCode.BACKSPACE && now.canUndoCommit && !key.alt && !key.shift ->
        HardCommand.Press(if (key.ctrl) KeyAction.UndoCommit else KeyAction.Backspace)
    key.code == HardCode.CHARACTER && now.isJapanese && !key.ctrl && !key.alt && key.char != null -> HardCommand.Press(KeyAction.Character(key.char.toString()))
    else -> remapped(key) ?: HardCommand.Pass
}

/** 入力先のアプリは刻印どおりの字を入れてしまうので、こちらで入れる */
private fun remapped(key: HardKey): HardCommand? =
    if (key.isRemapped && key.char != null && !key.ctrl && !key.alt) HardCommand.Press(KeyAction.Character(key.char.toString())) else null

private fun whileComposing(key: HardKey, now: HardKeyContext): HardCommand {
    if (key.ctrl) return withControl(key)
    if (key.alt) return HardCommand.CommitThenPass
    return when (key.code) {
        HardCode.CHARACTER -> {
            val number = key.char?.digitToIntOrNull()
            when {
                key.char == null -> HardCommand.CommitThenPass
                now.isNumbered && number != null && number > 0 -> HardCommand.Pick(number)
                else -> HardCommand.Press(KeyAction.Character(key.char.toString()))
            }
        }
        HardCode.SPACE -> when {
            !now.isConverting -> HardCommand.Press(KeyAction.Space)
            else -> if (key.shift) HardCommand.Previous else HardCommand.Next
        }
        HardCode.HENKAN, HardCode.TAB -> if (key.shift) HardCommand.Previous else HardCommand.Next
        HardCode.DOWN -> HardCommand.Next
        HardCode.UP -> HardCommand.Previous
        HardCode.LEFT, HardCode.RIGHT -> {
            val right = key.code == HardCode.RIGHT
            when {
                !now.isConverting -> HardCommand.CommitThenPass
                key.shift -> HardCommand.Press(KeyAction.ResizeSegment(longer = right))
                else -> HardCommand.Press(KeyAction.FocusSegment(forward = right))
            }
        }
        HardCode.ENTER -> HardCommand.Press(KeyAction.Enter)
        HardCode.BACKSPACE -> HardCommand.Press(KeyAction.Backspace)
        HardCode.ESCAPE -> HardCommand.Cancel
        HardCode.F6 -> HardCommand.Rewrite(Form.HIRAGANA)
        HardCode.F7 -> HardCommand.Rewrite(Form.KATAKANA)
        HardCode.F8 -> HardCommand.Rewrite(Form.HALF_KATAKANA)
        HardCode.F9 -> HardCommand.Rewrite(Form.FULL_ALPHABET)
        HardCode.F10 -> HardCommand.Rewrite(Form.HALF_ALPHABET)
        HardCode.MUHENKAN -> HardCommand.Rewrite(Form.NEXT_KANA)
        HardCode.LANGUAGE, HardCode.JAPANESE, HardCode.LATIN, HardCode.OTHER -> HardCommand.CommitThenPass
    }
}

/** F6 から F10 のない小さなキーボードでも使えるように、同じ操作を Ctrl にも置く */
private fun withControl(key: HardKey): HardCommand = when (key.char?.lowercaseChar()) {
    null -> if (key.code == HardCode.BACKSPACE) HardCommand.Press(KeyAction.DeleteWord) else HardCommand.CommitThenPass
    'u' -> HardCommand.Rewrite(Form.HIRAGANA)
    'i' -> HardCommand.Rewrite(Form.KATAKANA)
    'o' -> HardCommand.Rewrite(Form.HALF_KATAKANA)
    'p' -> HardCommand.Rewrite(Form.FULL_ALPHABET)
    't' -> HardCommand.Rewrite(Form.HALF_ALPHABET)
    'h' -> HardCommand.Press(KeyAction.Backspace)
    'm' -> HardCommand.Press(KeyAction.Enter)
    else -> HardCommand.CommitThenPass
}

/** 押されたキーをどう扱ったか */
enum class HardKeyResult {
    /** 入力先のアプリに、そのまま渡してよい */
    PASS,
    HANDLED,
    /** 先に文字を確定した。順番が入れ替わらないよう、確定と同じ道でアプリに送り直す */
    RESEND,
}
