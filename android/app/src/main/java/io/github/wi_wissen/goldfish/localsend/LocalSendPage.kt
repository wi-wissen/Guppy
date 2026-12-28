package io.github.wi_wissen.goldfish.localsend

/** One thing on the page of LocalSend, as Android tells an accessibility service about it. */
class UiNode(
    /** Its place among all, counted as they are drawn. */
    val at: Int,
    val parent: Int,
    val label: String = "",
    val isButton: Boolean = false,
    val clicks: Boolean = false,
    val selected: Boolean = false,
    val edits: Boolean = false,
    val scrolls: Boolean = false,
    val dismisses: Boolean = false,
    /** Android's own object. */
    val handle: Any? = null,
)

/**
 * What stands where in LocalSend. Nothing is found by its text, because that is in the language of the tablet, only by its
 * place (docs/LOCALSEND.md). Whatever is not as expected is null, and then nothing is touched.
 */
class LocalSendPage(private val nodes: List<UiNode>) {
    /** Nothing is drawn yet: the app is starting. */
    val isEmpty = nodes.none { it.label.isNotEmpty() || it.clicks || it.edits }

    /** What is written on the page: after a scroll something else. */
    val labels = nodes.map { it.label }

    /** Receive, send, settings. On every other page of LocalSend, for example during a transfer, they are missing. */
    private val tabs: List<UiNode>? = nodes.filter { it.clicks && '\n' in it.label }.groupBy { it.parent }.values
        .singleOrNull { it.size == TABS && it.count(UiNode::selected) == 1 }

    val field: UiNode? = nodes.singleOrNull { it.edits }

    /** "Cancel" and "Confirm" follow the field, then what closes the dialog from beside it. */
    val confirm: UiNode? = field?.let { field -> nodes.filter { it.at > field.at && it.clicks && it.isButton && !it.dismisses }.takeIf { it.size == 2 }?.last() }
    val dismiss: UiNode? = field?.let { nodes.lastOrNull { it.dismisses } }

    val hasTabs = tabs != null && field == null
    val isSending = tabs?.get(1)?.selected == true
    val receive: UiNode? = tabs?.get(0)
    val settings: UiNode? = tabs?.get(2)
    val scroller: UiNode? = nodes.singleOrNull { it.scrolls }

    /** The buttons of the server have only pictures (new start, stop), and the one with the name follows them. */
    private val server: List<UiNode>? = nodes.filter { it.clicks && it.isButton }.groupBy { it.parent }.values
        .singleOrNull { it.size >= 3 && it[0].label.isEmpty() && it[1].label.isEmpty() && it[2].label.isNotEmpty() }
    val restart: UiNode? = server?.get(0)
    val name: UiNode? = server?.get(2)

    /** The receive page names the last numbers of the addresses, "#16 #15", as soon as the server runs. */
    val isOnline = hasTabs && receive?.selected == true && nodes.any { NUMBERS.matches(it.label) }

    /** Others see this device under [name] now. Without the server the page shows only what would be its name. */
    fun answersAs(name: String) = isOnline && nodes.any { it.label == name }

    private companion object {
        const val TABS = 3
        val NUMBERS = Regex("#\\d+( #\\d+)*")
    }
}
