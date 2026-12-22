package ru.health360.app.ai

/** Conservative geometry heuristic, not document recognition. Input is a small grayscale image. */
internal object LabDocumentRegions {
    private data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun separated(other: Region, gap: Int, gray: IntArray, w: Int): Boolean {
            // A dark printed band inside one sheet can split its bright region.
            // Compare the gap with the background outside both regions. If the
            // backgrounds differ, the evidence is ambiguous: leave manual review.
            fun sameBackdrop(mid: Int, first: Int, last: Int): Boolean =
                first < 180 && last < 180 &&
                    kotlin.math.abs(mid - first) <= 25 && kotlin.math.abs(mid - last) <= 25
            val a = if (left <= other.left) this else other
            val b = if (a === this) other else this
            if (b.left - a.right >= gap) {
                val x = (a.right + b.left) / 2
                val lo = minOf(a.top, b.top) - 1
                val hi = maxOf(a.bottom, b.bottom) + 1
                val y = (maxOf(a.top, b.top) + minOf(a.bottom, b.bottom)) / 2
                if (sameBackdrop(gray[y*w+x], gray[lo*w+x], gray[hi*w+x])) return true
            }
            val upper = if (top <= other.top) this else other
            val lower = if (upper === this) other else this
            if (lower.top - upper.bottom >= gap) {
                val y = (upper.bottom + lower.top) / 2
                val lo = minOf(upper.left, lower.left) - 1
                val hi = maxOf(upper.right, lower.right) + 1
                val x = (maxOf(upper.left, lower.left) + minOf(upper.right, lower.right)) / 2
                if (sameBackdrop(gray[y*w+x], gray[y*w+lo], gray[y*w+hi])) return true
            }
            return false
        }
    }

    fun multiple(gray: IntArray, w: Int, h: Int): Boolean {
        require(w in 1..360 && h in 1..360 && gray.size == w * h)
        if (minOf(w, h) < 60) return false
        val size = gray.size
        val visited = BooleanArray(size)
        val queue = IntArray(size)
        val regions = mutableListOf<Region>()
        val minArea = size * .04
        val gap = maxOf(4, minOf(w, h) / 25)
        val margin = 2
        for (start in gray.indices) {
            if (start % 1024 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
            if (visited[start] || gray[start] < 180) continue
            var head = 0
            var tail = 1
            queue[0] = start
            visited[start] = true
            var left = w; var right = 0; var top = h; var bottom = 0
            fun visit(i: Int) {
                if (!visited[i] && gray[i] >= 180) {
                    visited[i] = true
                    queue[tail++] = i
                }
            }
            while (head < tail) {
                if (head % 1024 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
                val i = queue[head++]
                val x = i % w; val y = i / w
                left = minOf(left, x); right = maxOf(right, x)
                top = minOf(top, y); bottom = maxOf(bottom, y)
                if (x > 0) visit(i - 1)
                if (x + 1 < w) visit(i + 1)
                if (y > 0) visit(i - w)
                if (y + 1 < h) visit(i + w)
            }
            if (tail < minArea || left < margin || top < margin || right >= w - margin || bottom >= h - margin) continue
            val rw = right - left + 1; val rh = bottom - top + 1
            val boxArea = rw * rh
            if (rw < w * .12 || rh < h * .12 || rw.toDouble() / rh !in .30..3.3 || tail < boxArea * .72) continue
            // Require dark detail well inside the light rectangle, not just a border or glare.
            val insetX = maxOf(2, rw / 10); val insetY = maxOf(2, rh / 10)
            var ink = 0; var total = 0
            for (y in top + insetY..bottom - insetY) for (x in left + insetX..right - insetX) {
                total++
                if (gray[y * w + x] < 120) ink++
            }
            if (total == 0 || ink.toDouble() / total !in .008.. .24) continue
            val candidate = Region(left, top, right, bottom)
            if (regions.any { it.separated(candidate, gap, gray, w) }) return true
            regions += candidate
        }
        return false
    }
}
