package java.util

/**
 * Substitute for java.util.ArrayDeque based on kotlin.collections.ArrayDeque, with the Java names (peek, poll ...).
 * As in Java, peek and poll return null on an empty queue, even if the type does not show this (platform type).
 */
@Suppress("UNCHECKED_CAST")
class ArrayDeque<E>(initialCapacity: Int = 16) : AbstractMutableList<E>() {
    private val d = kotlin.collections.ArrayDeque<E>(initialCapacity)

    override val size: Int get() = d.size
    override fun get(index: Int): E = d[index]
    override fun set(index: Int, element: E): E = d.set(index, element)
    override fun add(index: Int, element: E) = d.add(index, element)
    override fun removeAt(index: Int): E = d.removeAt(index)

    fun addFirst(e: E) = d.addFirst(e)
    fun addLast(e: E) = d.addLast(e)
    fun offerFirst(e: E): Boolean { d.addFirst(e); return true }
    fun offerLast(e: E): Boolean { d.addLast(e); return true }
    fun offer(e: E): Boolean = offerLast(e)
    fun push(e: E) = d.addFirst(e)
    fun pop(): E = removeFirst()
    fun peekFirst(): E = d.firstOrNull() as E
    fun peekLast(): E = d.lastOrNull() as E
    fun peek(): E = peekFirst()
    fun pollFirst(): E = d.removeFirstOrNull() as E
    fun pollLast(): E = d.removeLastOrNull() as E
    fun poll(): E = pollFirst()
    fun getFirst(): E = d.firstOrNull() ?: throw NoSuchElementException()
    fun getLast(): E = d.lastOrNull() ?: throw NoSuchElementException()
    fun elementSymbol(): E = getFirst()
    fun remove(): E = removeFirst()
}
