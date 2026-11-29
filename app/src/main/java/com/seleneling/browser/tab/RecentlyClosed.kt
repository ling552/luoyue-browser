package com.seleneling.browser.tab

import android.content.Context

data class ClosedTab(val id: String, val url: String, val title: String, val closedAt: Long)

/**
 * 「最近关闭」：关闭的普通标签，以及启动询问时选择「不恢复」的整批页面。
 * 隐身标签不进入这里。最多保留 [CAP] 条，新的在前。
 */
object RecentlyClosedCodec {
    const val CAP = 50

    fun encode(items: List<ClosedTab>): String = buildString {
        append("v1")
        items.take(CAP).forEach { t ->
            append('\n').append(esc(t.id)).append('\t').append(esc(t.url)).append('\t')
                .append(esc(t.title)).append('\t').append(t.closedAt)
        }
    }

    fun decode(raw: String?): List<ClosedTab> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = raw.split('\n')
        if (lines.firstOrNull() != "v1") return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 4) null
            else ClosedTab(unesc(p[0]), unesc(p[1]), unesc(p[2]), p[3].toLongOrNull() ?: 0L)
                .takeIf { it.url.isNotBlank() }
        }
    }

    fun add(existing: List<ClosedTab>, incoming: List<ClosedTab>): List<ClosedTab> {
        val seen = incoming.map { it.id }.toMutableSet()
        return (incoming + existing.filter { it.id !in seen }).take(CAP)
    }

    fun fromPersisted(tabs: List<PersistedTab>, closedAt: Long): List<ClosedTab> =
        tabs.filter { it.url.isNotBlank() }.map { ClosedTab(it.id, it.url, it.title, closedAt) }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")
    private fun unesc(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    else -> out.append(s[i + 1])
                }
                i += 2
            } else { out.append(c); i++ }
        }
        return out.toString()
    }
}

class RecentlyClosedStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("luoyue_tabs", Context.MODE_PRIVATE)

    fun load(): List<ClosedTab> = RecentlyClosedCodec.decode(prefs.getString(KEY, null))

    fun save(items: List<ClosedTab>) {
        prefs.edit().putString(KEY, RecentlyClosedCodec.encode(items.take(RecentlyClosedCodec.CAP))).apply()
    }

    fun add(tabs: List<PersistedTab>, closedAt: Long = System.currentTimeMillis()) {
        save(RecentlyClosedCodec.add(load(), RecentlyClosedCodec.fromPersisted(tabs, closedAt)))
    }

    fun add(tab: PersistedTab, closedAt: Long = System.currentTimeMillis()) = add(listOf(tab), closedAt)

    fun remove(id: String) = save(load().filter { it.id != id })

    fun pop(id: String): ClosedTab? {
        val all = load()
        val found = all.find { it.id == id } ?: return null
        save(all.filter { it.id != id })
        return found
    }

    private companion object { const val KEY = "recently_closed" }
}
