package io.github.mbaliga.fylz.browse

/** What the user did to a row or cell. */
enum class ItemGesture { TAP, LONG_PRESS }

/** What the browser does about it. */
enum class ItemAction {
    /** Open the folder, or open the file in the app that handles it. */
    OPEN,

    /** The quick-preview card, with an action to add the file to the selection. */
    QUICK_PREVIEW,

    /** The quick-preview card, and the file is selected too. */
    PREVIEW_AND_SELECT,

    /** Flip this item in or out of the selection. */
    TOGGLE_SELECT,

    /** Start selecting, beginning with this item. */
    BEGIN_SELECTION,
}

/**
 * What a tap and a long press do, in one place so the rules can be asserted instead of being
 * scattered across the list and grid items.
 *
 * - A long press is always the quick preview, for files and folders alike, and it never selects:
 *   a preview is for looking. Selecting starts from the menu's Select, or from the preview's own
 *   select button.
 * - While selecting, every tap toggles the item.
 * - Otherwise a tap opens a folder, and opens a file in the app that handles it — unless "tap to
 *   preview" is on (the default), when a tap on a file is the quick preview too.
 */
object TapPolicy {

    fun actionFor(
        gesture: ItemGesture,
        selecting: Boolean,
        tapToPreview: Boolean,
        isDirectory: Boolean,
    ): ItemAction = when {
        gesture == ItemGesture.LONG_PRESS -> ItemAction.QUICK_PREVIEW
        selecting -> ItemAction.TOGGLE_SELECT
        isDirectory -> ItemAction.OPEN
        tapToPreview -> ItemAction.QUICK_PREVIEW
        else -> ItemAction.OPEN
    }
}
