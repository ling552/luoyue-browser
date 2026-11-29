package com.seleneling.browser

import com.seleneling.browser.script.UserScriptStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScriptUndoTest {
    private fun src(name: String) =
        "// ==UserScript==\n// @name $name\n// @match https://a.test/*\n// @grant GM_xmlhttpRequest\n// @connect api.a.test\n// ==/UserScript==\nconsole.log('$name');"

    @Test fun undoRestoresCodeStateGrantsValuesAndPosition() {
        val store = UserScriptStore(RuntimeEnvironment.getApplication())
        val first = store.install(src("One"), emptySet(), null)
        val target = store.install(src("Two"), setOf("api.a.test"), "https://a.test/two.user.js")
        store.install(src("Three"), emptySet(), null)
        store.setEnabled(target.id, false)
        store.gmSet(target.id, "count", "3")
        val before = store.scripts.value.first { it.id == target.id }

        val deleted = store.delete(target.id)!!
        assertEquals(listOf("One", "Three"), store.scripts.value.map { it.meta.name })
        assertEquals("{}", store.gmAll(target.id).toString())

        store.restore(deleted)
        val after = store.scripts.value
        assertEquals(listOf("One", "Two", "Three"), after.map { it.meta.name }) // 原位置
        val restored = after[1]
        assertEquals(before, restored) // 源码、启用状态（停用）、授权域名、来源网址都一样
        assertEquals(false, restored.enabled)
        assertEquals(setOf("api.a.test"), restored.grantedHosts)
        assertEquals(3, store.gmAll(target.id).getInt("count"))

        // 重新从磁盘加载也一致（源码文件和索引都写回了）
        val reloaded = UserScriptStore(RuntimeEnvironment.getApplication()).scripts.value
        assertEquals(after, reloaded)
        assertTrue(store.readSource(reloaded.first { it.id == target.id }).contains("console.log('Two')")) // 0.3.2：正文在文件里，按需读取
        assertNull(store.delete("missing"))
        assertEquals(first.id, reloaded.first().id)
    }
}
