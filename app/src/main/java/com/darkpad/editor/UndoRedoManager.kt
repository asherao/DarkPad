package com.darkpad.editor

class UndoRedoManager(private val maxHistory: Int = 100) {

    data class Snapshot(val text: String, val cursor: Int)

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var lastEditTime = 0L
    var isApplying = false

    fun reset(initialText: String, cursor: Int = 0) {
        undoStack.clear()
        redoStack.clear()
        undoStack.addLast(Snapshot(initialText, cursor))
        lastEditTime = 0L
    }

    fun record(newText: String, cursor: Int) {
        if (isApplying) return
        val top = undoStack.lastOrNull()
        if (top != null && top.text == newText) return

        val now = System.currentTimeMillis()
        // Merge rapid typing bursts within 650ms for cleaner undo steps
        if (undoStack.size > 1 && now - lastEditTime < 650 && kotlin.math.abs(newText.length - (top?.text?.length ?: 0)) <= 2) {
            undoStack.removeLast()
        }
        undoStack.addLast(Snapshot(newText, cursor))
        if (undoStack.size > maxHistory) undoStack.removeFirst()
        redoStack.clear()
        lastEditTime = now
    }

    fun canUndo(): Boolean = undoStack.size > 1
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun undo(): Snapshot? {
        if (!canUndo()) return null
        val current = undoStack.removeLast()
        redoStack.addLast(current)
        return undoStack.last()
    }

    fun redo(): Snapshot? {
        if (!canRedo()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(next)
        return next
    }
}
