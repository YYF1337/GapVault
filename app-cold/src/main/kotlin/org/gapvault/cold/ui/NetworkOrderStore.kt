package org.gapvault.cold.ui

import android.content.Context
import org.gapvault.core.network.NetworkCatalog

/** 网络列表顺序的本地持久化；非敏感数据。 */
internal object NetworkOrderStore {

    private const val PREFS = "gapvault.network_order"
    private const val KEY = "order"
    private const val SEPARATOR = ","

    fun load(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
        val saved = raw?.split(SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()
        return NetworkCatalog.ordered(saved).map { it.networkKey }
    }

    fun save(context: Context, keys: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, keys.joinToString(SEPARATOR))
            .apply()
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY)
            .apply()
    }
}
