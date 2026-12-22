package com.privatevault.app

/**
 * The vault's screens on a narrow layout, bottom to top: the list, Password health, the item page, search, the
 * editor. VaultHome draws them in this order. This says which are covered (hidden from screen readers) and where
 * Back goes. On a wide layout the item, the editor and search sit beside or inside the list's screen instead.
 */
internal class VaultLayers(private val wide: Boolean, private val item: Boolean, private val editor: Boolean,
    private val search: Boolean, private val health: Boolean) {
    private val overList get() = !wide && (editor || item || search)

    val listCovered get() = overList || health
    val healthCovered get() = overList

    val itemShown get() = !wide && item && !editor
    /** A tag on the item's page opened search over it. */
    val itemCovered get() = itemShown && search
    /** Back closes search first, then the item. */
    val itemTakesBack get() = itemShown && !search

    val searchShown get() = !wide && search && !editor
}
