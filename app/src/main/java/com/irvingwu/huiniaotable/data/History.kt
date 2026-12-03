package com.irvingwu.huiniaotable.data

/** 带标签的撤销 / 重做栈。状态不可变，所以只保存快照引用，开销很小。 */
data class History<T>(
    val past: List<Pair<String, T>> = emptyList(),
    val future: List<Pair<String, T>> = emptyList(),
    val limit: Int = 50,
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()
    val undoLabel: String? get() = past.lastOrNull()?.first
    val redoLabel: String? get() = future.lastOrNull()?.first

    /** 记录「做 [label] 之前的状态是 [before]」；新操作会清空重做栈。 */
    fun record(label: String, before: T): History<T> = copy(past = (past + (label to before)).takeLast(limit), future = emptyList())

    /** 撤销：返回要恢复的旧状态和新历史；[current] 进入重做栈。 */
    fun undo(current: T): Pair<T, History<T>>? {
        val (label, before) = past.lastOrNull() ?: return null
        return before to copy(past = past.dropLast(1), future = future + (label to current))
    }

    fun redo(current: T): Pair<T, History<T>>? {
        val (label, after) = future.lastOrNull() ?: return null
        return after to copy(past = past + (label to current), future = future.dropLast(1))
    }
}
