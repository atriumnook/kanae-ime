package app.kanae.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val SYMBOLS_KEY = "絵文字・顔文字・記号"

/** 打っていない間だけ、候補の代わりに出す。 */
@Composable
internal fun Toolbar(state: KeyboardUiState, hand: Hand, onAction: (KeyAction) -> Unit) {
    Row {
        if (!state.isDirectInput) {
            BarButton(KeyIcon.EMOJI, SYMBOLS_KEY) { onAction(KeyAction.ShowPane(Pane.SYMBOLS)) }
            // QWERTY には12キーへ戻るキーがあるので、ここには行きだけを置く
            if (state.isFlick) BarButton(KeyIcon.QWERTY, "QWERTYに切り替え") { onAction(KeyAction.ToggleQwerty) }
        }
        if (!state.isTablet && hand == Hand.BOTH) {
            BarButton(KeyIcon.ONE_HAND, "片手で使う") { onAction(KeyAction.SetHand(Hand.RIGHT)) }
        }
        BarButton(KeyIcon.SETTINGS, "Kanaeの設定") { onAction(KeyAction.OpenSettings) }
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
