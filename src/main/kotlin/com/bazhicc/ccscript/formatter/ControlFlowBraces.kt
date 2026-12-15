package com.bazhicc.ccscript.formatter

import com.intellij.openapi.progress.ProgressManager

/** Compose authorized structural edits with the subsequent whitespace-formatting pass. */
object ControlFlowBraces {
    private fun countBefore(values: IntArray, offset: Int, inclusive: Boolean): Int {
        var low = 0
        var high = values.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (values[middle] < offset || inclusive && values[middle] == offset) low = middle + 1 else high = middle
        }
        return low
    }

    private class EditOffsets(private val edits: List<Replacement>) {
        private val starts = IntArray(edits.size)
        private val ends = IntArray(edits.size)
        private val changedStarts = IntArray(edits.size)
        private val changedEnds = IntArray(edits.size)
        private val deltas = IntArray(edits.size + 1)

        init {
            for ((index, edit) in edits.withIndex()) {
                if (index and 255 == 0) ProgressManager.checkCanceled()
                starts[index] = edit.start
                ends[index] = edit.end
                changedStarts[index] = edit.start + deltas[index]
                changedEnds[index] = changedStarts[index] + edit.text.length
                deltas[index + 1] = deltas[index] + edit.text.length - (edit.end - edit.start)
            }
        }

        fun original(offset: Int, end: Boolean): Int {
            // The first inclusive end preserves the original behavior at adjacent/deleted edit boundaries.
            val index = countBefore(changedEnds, offset, false)
            if (index < edits.size && changedStarts[index] <= offset)
                return if (end) edits[index].end else edits[index].start
            return offset - deltas[index]
        }

        fun before(offset: Int): Int = offset + deltas[minOf(
            countBefore(ends, offset, true), countBefore(starts, offset, false))]

        fun after(offset: Int): Int = offset + deltas[countBefore(starts, offset, true)]
    }

    /** Compose insertions with clang's subsequent whitespace edits in original document coordinates. */
    fun compose(text: String, insertions: List<Replacement>, edits: List<Replacement>): List<Replacement> {
        val offsets = EditOffsets(insertions)
        val regions = (insertions.map { FormatRange(it.start, it.end) } +
            edits.map { FormatRange(offsets.original(it.start, false), offsets.original(it.end, true)) }).sortedBy { it.start }
        val merged = mutableListOf<FormatRange>()
        for ((index, region) in regions.withIndex()) {
            if (index and 255 == 0) ProgressManager.checkCanceled()
            val previous = merged.lastOrNull()
            if (previous != null && region.start <= previous.end)
                merged[merged.lastIndex] = FormatRange(previous.start, maxOf(previous.end, region.end))
            else merged += region
        }
        val intermediate = FormatterEngine.applyReplacements(text, insertions)
        var nextEdit = 0
        return merged.mapIndexed { index, region ->
            if (index and 255 == 0) ProgressManager.checkCanceled()
            val start = offsets.before(region.start)
            val end = offsets.after(region.end)
            val value = StringBuilder()
            var cursor = start
            // Both regions and replacements are ordered; visit each whitespace edit once.
            while (nextEdit < edits.size && edits[nextEdit].start <= end) {
                val edit = edits[nextEdit++]
                require(edit.start >= cursor && edit.end <= end) { "Formatting edit outside its composed region" }
                value.append(intermediate, cursor, edit.start).append(edit.text)
                cursor = edit.end
            }
            value.append(intermediate, cursor, end)
            Replacement(region.start, region.end, value.toString())
        }
    }

    fun shiftedRanges(ranges: List<FormatRange>, insertions: List<Replacement>): List<FormatRange> {
        val offsets = EditOffsets(insertions)
        return ranges.map { FormatRange(offsets.before(it.start), offsets.after(it.end)) }
    }
}
