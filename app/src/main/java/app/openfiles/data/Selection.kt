package app.openfiles.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.util.BitSet

/** Index-based selection backed by a BitSet: select-all / invert on 100k rows is effectively instant. */
class Selection {
    private var bits = BitSet()
    private var base = BitSet()
    private var version by mutableIntStateOf(0)

    val count: Int get() { version; return bits.cardinality() }
    val active: Boolean get() { version; return !bits.isEmpty }
    fun isSelected(i: Int): Boolean { version; return bits[i] }

    fun toggle(i: Int) { bits.flip(i); version++ }
    fun clear() { bits.clear(); version++ }
    fun selectAll(n: Int) { bits.set(0, n); version++ }
    fun invert(n: Int) { bits.flip(0, n); version++ }
    fun beginDrag(i: Int) { base = bits.clone() as BitSet; bits.set(i); version++ }
    fun dragTo(anchor: Int, i: Int) {
        bits = base.clone() as BitSet
        bits.set(minOf(anchor, i), maxOf(anchor, i) + 1); version++
    }
    fun <T> pick(items: List<T>): List<T> {
        val out = ArrayList<T>(bits.cardinality()); var i = bits.nextSetBit(0)
        while (i in 0 until items.size) { out.add(items[i]); i = bits.nextSetBit(i + 1) }
        return out
    }
}
