package app.kanae.ime.android

import android.content.Context
import android.graphics.Rect
import android.util.Size
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlineContentView
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * パスワード管理アプリなどが出す候補。中身は候補を出すアプリが描き、Kanae からは読めない。
 * 押したときの入力も、そのアプリとシステムが行う。
 */
internal class InlineSuggestions(private val context: Context) {
    /** 候補を並べた段。候補がなければ null */
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
        private set

    /** 遅れて描き終わった、前の欄の候補を見分ける */
    private var round = 0

    fun request(): InlineSuggestionsRequest {
        val style = UiVersions.newStylesBuilder().addStyle(InlineSuggestionUi.newStyleBuilder().build()).build()
        val spec = InlinePresentationSpec.Builder(Size(px(48), px(HEIGHT)), Size(px(240), px(HEIGHT))).setStyle(style).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(MAX).build()
    }

    fun show(response: InlineSuggestionsResponse) {
        clear()
        val now = round
        val views = arrayOfNulls<InlineContentView>(response.inlineSuggestions.size)
        response.inlineSuggestions.forEachIndexed { index, suggestion ->
            suggestion.inflate(context, Size(WRAP_CONTENT, px(HEIGHT)), context.mainExecutor) { view ->
                if (now == round && view != null) {
                    views[index] = view
                    val ready = views.filterNotNull()
                    content = { Row(ready) }
                }
            }
        }
    }

    fun clear() {
        round++
        content = null
    }

    @Composable
    private fun Row(views: List<InlineContentView>) = AndroidView(
        factory = { HorizontalScrollView(it).apply { isHorizontalScrollBarEnabled = false; addView(LinearLayout(it)) } },
        modifier = Modifier.fillMaxWidth().height(HEIGHT.dp),
        update = { scroll ->
            val row = scroll.getChildAt(0) as LinearLayout
            row.removeAllViews()
            for (view in views) {
                (view.parent as? LinearLayout)?.removeView(view)
                row.addView(view)
            }
            // 候補はほかの表示の上に重ねて描かれるので、段からはみ出す分を自分で切り取る
            fun trim() = views.forEach { v ->
                v.clipBounds = Rect(scroll.scrollX - v.left, 0, scroll.scrollX + scroll.width - v.left, v.height)
            }
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> trim() }
            row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> trim() }
        },
    )

    private fun px(dp: Int) = (dp * context.resources.displayMetrics.density).toInt()

    private companion object {
        /** 道具の段と同じ高さに収める */
        const val HEIGHT = 40
        const val MAX = 6
    }
}
