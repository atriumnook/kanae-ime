package app.kanae.ime.android

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.View
import app.kanae.ui.KeyFeedback
import app.kanae.ui.KeySound
import app.kanae.ui.TypingSettings

/** 権限の要らない、View の触覚とシステムの打鍵音を使う。強さと音量は端末の設定に従う。 */
internal class ViewKeyFeedback(private val view: View, private val settings: () -> TypingSettings) : KeyFeedback {
    private val audio = view.context.getSystemService(AudioManager::class.java)

    override fun press(sound: KeySound) {
        val now = settings()
        if (now.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
        if (now.sound) {
            val effect = when (sound) {
                KeySound.STANDARD -> AudioManager.FX_KEYPRESS_STANDARD
                KeySound.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeySound.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                KeySound.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            }
            // 音量を渡さない呼び方は、端末の「タッチ操作音」が切れていると鳴らない
            audio?.playSoundEffect(effect, DEFAULT_VOLUME)
        }
    }

    override fun step() {
        if (settings().haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private companion object {
        const val DEFAULT_VOLUME = -1f
    }
}
