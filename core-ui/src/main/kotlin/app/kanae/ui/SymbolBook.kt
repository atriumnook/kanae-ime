package app.kanae.ui

/** 絵文字・顔文字・記号の一覧。中身はアプリの assets/symbols.tsv にあり、tools/symbols.py で作る。 */
data class SymbolBook(val kinds: List<Kind> = emptyList()) {
    data class Kind(val name: String, val groups: List<Group>)
    data class Group(val name: String, val items: List<String>)

    companion object {
        /** 1行が1つの分類。種類、分類の名前、中身をタブで区切る。新しい絵文字は端末の書体にないことがあるので、[canShow] で除く */
        fun parse(text: String, canShow: (String) -> Boolean = { true }): SymbolBook =
            SymbolBook(
                text.lineSequence().filter { it.isNotEmpty() }.map { it.split('\t') }
                    .groupBy({ it[0] }, { Group(it[1], it.drop(2).filter { item -> it[0] != EMOJI || canShow(item) }) })
                    .map { (name, groups) -> Kind(name, groups.filter { it.items.isNotEmpty() }) },
            )
    }
}

/** [recent] の先頭に [text] を移す */
fun rememberSymbol(recent: List<String>, text: String): List<String> = (listOf(text) + (recent - text)).take(MAX_RECENT)

private const val EMOJI = "絵文字"
private const val MAX_RECENT = 40
