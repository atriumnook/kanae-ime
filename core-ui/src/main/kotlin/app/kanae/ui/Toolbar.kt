package app.kanae.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val SYMBOLS_KEY = "絵文字・顔文字・記号"
internal const val CLIPS_KEY = "コピーした文と定型文"

/** 打っていない間だけ、候補の代わりに出す。 */
@Composable
internal fun Toolbar(state: KeyboardUiState, hand: Hand, onAction: (KeyAction) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        // キーがないと、いまの言語も切り替え方も見えない
        if (state.isBarOnly && !state.isDirectInput) {
            BarButton(LANGUAGE_KEY, { onAction(KeyAction.ToggleLanguage) }) {
                Text(if (state.isJapanese) "あ" else "A", color = it, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (!state.isDirectInput) {
            BarButton(KeyIcon.EMOJI, SYMBOLS_KEY) { onAction(KeyAction.ShowPane(Pane.SYMBOLS)) }
            BarButton(KeyIcon.CLIP, CLIPS_KEY) { onAction(KeyAction.ShowPane(Pane.CLIPS)) }
            // QWERTY には12キーへ戻るキーがあるので、ここには行きだけを置く
            if (state.isFlick && !state.isBarOnly) BarButton(KeyIcon.QWERTY, "QWERTYに切り替え") { onAction(KeyAction.ToggleQwerty) }
        }
        if (!state.canFloat && !state.isBarOnly && hand == Hand.BOTH) {
            BarButton(KeyIcon.ONE_HAND, "片手で使う") { onAction(KeyAction.SetHand(Hand.RIGHT)) }
        }
        if (state.canFloat && !state.isBarOnly) {
            BarButton(KeyIcon.FLOAT, if (state.isFloating) "キーボードを下に戻す" else "キーボードを浮かせる", state.isFloating) {
                onAction(KeyAction.ToggleFloating)
            }
        }
        if (state.hasHardware) {
            BarButton(KeyIcon.QWERTY, if (state.isBarOnly) "画面のキーを出す" else "画面のキーをしまう", !state.isBarOnly) { onAction(KeyAction.ToggleKeys) }
        }
        BarButton(KeyIcon.SETTINGS, "Kanaeの設定") { onAction(KeyAction.OpenSettings) }
        // そのときだけ使えるもの。ほかのボタンの位置を動かさないよう、反対の端に出す
        Spacer(Modifier.weight(1f))
        if (state.hasSelection) {
            BarButton(KeyIcon.ADD_WORD, "選んだ語を単語登録") { onAction(KeyAction.RegisterWord) }
            BarButton(KeyIcon.RECONVERT, "選んだ所を変換し直す") { onAction(KeyAction.Reconvert) }
        } else if (state.canUndoCommit) {
            BarButton(KeyIcon.UNDO, "確定を取り消す") { onAction(KeyAction.UndoCommit) }
        }
    }
}

/** 片手で使うときに、空いた側に出す */
@Composable
internal fun HandKeys(hand: Hand, onAction: (KeyAction) -> Unit, keyHeight: Dp, modifier: Modifier) {
    Column(modifier) {
        val (icon, other) = if (hand == Hand.RIGHT) KeyIcon.LEFT to Hand.LEFT else KeyIcon.RIGHT to Hand.RIGHT
        val move = if (other == Hand.LEFT) "左へ寄せる" else "右へ寄せる"
        TapKey(move, KeyStyle.FUNCTION, { onAction(KeyAction.SetHand(other)) }, Modifier.height(keyHeight * 2), waits = true) { KeyIconImage(icon, it) }
        TapKey("両手の幅に戻す", KeyStyle.FUNCTION, { onAction(KeyAction.SetHand(Hand.BOTH)) }, Modifier.height(keyHeight), waits = true) {
            KeyIconImage(KeyIcon.EXPAND, it)
        }
        Spacer(Modifier.height(4.dp))
    }
}
