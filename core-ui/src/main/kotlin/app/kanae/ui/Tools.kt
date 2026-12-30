package app.kanae.ui

/** ツールバーに置けるもの。設定だけは、いつも右端に固定する。 */
enum class Tool { CLIPBOARD, LAYOUT, ONE_HAND, HOLD, SPLIT, FLOATING, DICTIONARY, THEME, SYMBOLS;

    companion object {
        /** スマートフォンで、初めに置いておくもの */
        val PHONE = listOf(CLIPBOARD, LAYOUT, ONE_HAND, DICTIONARY)
        /** タブレット。いまの配列で使えないものは出ない */
        val TABLET = listOf(CLIPBOARD, LAYOUT, HOLD, SPLIT, FLOATING)

        /** 保存した名前から戻す。知らない名前は飛ばし、数が合わなければ初めの並びにする */
        fun parse(names: String?, default: List<Tool>): List<Tool> =
            names?.split(',')?.mapNotNull { name -> entries.find { it.name == name } }?.distinct()?.takeIf { it.size == default.size } ?: default
    }
}

/** いまの画面での、ツールの名前と動き */
internal class ToolItem(
    val label: String,
    /** 読み上げの名前。押すと何が起きるかまで言う */
    val description: String,
    val icon: KeyIcon,
    /** 入れたり切ったりするものなら、いまの状態 */
    val isOn: Boolean? = null,
    val action: KeyAction,
)

/** いまの配列や欄で使えなければ null */
internal fun KeyboardUiState.itemOf(tool: Tool, settings: TypingSettings): ToolItem? {
    val hasKeys = !isBarOnly
    return when (tool) {
        Tool.CLIPBOARD -> {
            val isOpen = pane == Pane.CLIPS
            ToolItem("クリップボード", CLIPS_KEY, KeyIcon.CLIP, isOpen, KeyAction.ShowPane(if (isOpen) Pane.LETTERS else Pane.CLIPS)).takeIf { !isDirectInput }
        }
        Tool.LAYOUT -> when {
            !hasKeys || isDirectInput -> null
            isFlick -> ToolItem("QWERTY", "QWERTYに切り替え", KeyIcon.QWERTY, action = KeyAction.ToggleQwerty)
            else -> ToolItem("12キー", "12キーに切り替え", KeyIcon.TWELVE_KEYS, action = KeyAction.ToggleQwerty)
        }
        Tool.ONE_HAND -> {
            val isOn = settings.hand != Hand.BOTH
            ToolItem("片手モード", if (isOn) "片手モードを解除" else "片手モードにする", KeyIcon.ONE_HAND, isOn, KeyAction.SetHand(if (isOn) Hand.BOTH else Hand.RIGHT)).takeIf { hasKeys && !canFloat }
        }
        Tool.HOLD -> ToolItem("両手持ち", if (settings.tabletHold) "両手持ちを解除" else "両手持ちにする", KeyIcon.ONE_HAND, settings.tabletHold, KeyAction.ToggleHold).takeIf { hasKeys && isTabletPad }
        Tool.SPLIT -> {
            val isOn = layout == KeyboardLayout.SPLIT_QWERTY
            ToolItem("分割", if (isOn) "分割を解除" else "分割にする", KeyIcon.SPLIT, isOn, KeyAction.ToggleSplit).takeIf { hasKeys && isTablet && !isFlick }
        }
        Tool.FLOATING ->
            ToolItem("フローティング", if (isFloating) "フローティングを解除" else "フローティングにする", KeyIcon.FLOAT, isFloating, KeyAction.ToggleFloating)
                .takeIf { hasKeys && canFloat }
        Tool.DICTIONARY -> ToolItem("ユーザー辞書", "ユーザー辞書", KeyIcon.BOOK, action = KeyAction.OpenDictionary).takeIf { !isDirectInput }
        Tool.THEME -> ToolItem("テーマ", "テーマ", KeyIcon.LOOK, action = KeyAction.OpenTheme)
        Tool.SYMBOLS -> ToolItem("絵文字・記号", SYMBOLS_KEY, KeyIcon.EMOJI, action = KeyAction.ShowPane(Pane.SYMBOLS)).takeIf { !isDirectInput }
    }
}

/** 並べ替えで選んだもの。[inBar] ならツールバーの1つ、そうでなければ一覧の1つ */
internal data class PickedTool(val tool: Tool, val inBar: Boolean)

/** ツールバーの [slot] に [other] を置く。もうツールバーにあれば、場所を入れ替える */
internal fun List<Tool>.placing(slot: Tool, other: Tool): List<Tool> = map {
    when (it) {
        slot -> other
        other -> slot
        else -> it
    }
}
