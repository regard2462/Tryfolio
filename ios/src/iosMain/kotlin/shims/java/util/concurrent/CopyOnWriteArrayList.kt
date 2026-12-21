package java.util.concurrent

import app.tryfolio.ios.Sperre

/*
 * Substitute for CopyOnWriteArrayList and ConcurrentLinkedDeque: every access under the common lock, iterations
 * go over a snapshot as in Java (no ConcurrentModificationException).
 */

class CopyOnWriteArrayList<E> private constructor(private val l: ArrayList<E>, @Suppress("UNUSED_PARAMETER") marke: Unit) : AbstractMutableList<E>() {
    constructor() : this(ArrayList(), Unit)
    constructor(c: Collection<E>) : this(ArrayList(c), Unit)

    override val size: Int get() = Sperre.mit { l.size }
    override fun get(index: Int): E = Sperre.mit { l[index] }
    override fun set(index: Int, element: E): E = Sperre.mit { l.set(index, element) }
    override fun add(index: Int, element: E) = Sperre.mit { l.add(index, element) }
    override fun add(element: E): Boolean = Sperre.mit { l.add(element) }
    override fun removeAt(index: Int): E = Sperre.mit { l.removeAt(index) }
    override fun remove(element: E): Boolean = Sperre.mit { l.remove(element) }
    override fun clear() = Sperre.mit { l.clear() }
    override fun contains(element: E): Boolean = Sperre.mit { l.contains(element) }
    override fun indexOf(element: E): Int = Sperre.mit { l.indexOf(element) }

    fun addIfAbsent(e: E): Boolean = Sperre.mit { if (l.contains(e)) false else l.add(e) }

    override fun iterator(): MutableIterator<E> = pictureOf().iterator()
    override fun listIterator(): MutableListIterator<E> = pictureOf().listIterator()
    override fun listIterator(index: Int): MutableListIterator<E> = pictureOf().listIterator(index)

    private fun pictureOf(): MutableList<E> = Sperre.mit { ArrayList(l) }
}

class ConcurrentLinkedDeque<E> : AbstractMutableCollection<E>() {
    private val d = kotlin.collections.ArrayDeque<E>()

    override val size: Int get() = Sperre.mit { d.size }
    override fun isEmpty(): Boolean = Sperre.mit { d.isEmpty() }

    private fun requireNotNullValue(e: Any?) { if (e == null) throw NullPointerException() }

    override fun add(element: E): Boolean { addLast(element); return true }
    fun addFirst(e: E) { requireNotNullValue(e); Sperre.mit { d.addFirst(e) } }
    fun addLast(e: E) { requireNotNullValue(e); Sperre.mit { d.addLast(e) } }
    fun offer(e: E): Boolean = offerLast(e)
    fun offerFirst(e: E): Boolean { addFirst(e); return true }
    fun offerLast(e: E): Boolean { addLast(e); return true }
    fun push(e: E) = addFirst(e)

    // As in Java: null on an empty queue, even if the type does not show this (platform type)
    @Suppress("UNCHECKED_CAST")
    fun peekFirst(): E = Sperre.mit { d.firstOrNull() } as E

    @Suppress("UNCHECKED_CAST")
    fun peekLast(): E = Sperre.mit { d.lastOrNull() } as E
    fun peek(): E = peekFirst()

    @Suppress("UNCHECKED_CAST")
    fun pollFirst(): E = Sperre.mit { d.removeFirstOrNull() } as E

    @Suppress("UNCHECKED_CAST")
    fun pollLast(): E = Sperre.mit { d.removeLastOrNull() } as E
    fun poll(): E = pollFirst()
    fun pop(): E = removeFirst()
    fun getFirst(): E = Sperre.mit { if (d.isEmpty()) throw NoSuchElementException() else d.first() }
    fun getLast(): E = Sperre.mit { if (d.isEmpty()) throw NoSuchElementException() else d.last() }
    fun removeFirst(): E = Sperre.mit { if (d.isEmpty()) throw NoSuchElementException() else d.removeFirst() }
    fun removeLast(): E = Sperre.mit { if (d.isEmpty()) throw NoSuchElementException() else d.removeLast() }

    override fun remove(element: E): Boolean = Sperre.mit { d.remove(element) }
    override fun contains(element: E): Boolean = Sperre.mit { d.contains(element) }
    override fun clear() = Sperre.mit { d.clear() }

    override fun iterator(): MutableIterator<E> = Sperre.mit { ArrayList(d) }.iterator()
}
