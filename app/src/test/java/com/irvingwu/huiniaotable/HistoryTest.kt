package com.irvingwu.huiniaotable

import com.irvingwu.huiniaotable.data.History
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryTest {
    @Test
    fun `撤销重做按顺序进行 新操作清空重做栈`() {
        var history = History<Int>()
        var value = 0
        fun apply(label: String, next: Int) { history = history.record(label, value); value = next }
        apply("a", 1)
        apply("b", 2)
        history.undo(value)!!.let { (v, h) -> value = v; history = h }
        assertEquals(1, value)
        assertEquals("b", history.redoLabel)
        history.redo(value)!!.let { (v, h) -> value = v; history = h }
        assertEquals(2, value)
        history.undo(value)!!.let { (v, h) -> value = v; history = h }
        apply("c", 3)
        assertFalse(history.canRedo)
        assertNull(history.redo(value))
        assertEquals(listOf("a", "c"), history.past.map { it.first })
    }

    @Test
    fun `历史长度有上限`() {
        var history = History<Int>(limit = 3)
        repeat(10) { history = history.record("$it", it) }
        assertEquals(listOf(7, 8, 9), history.past.map { it.second })
    }
}
