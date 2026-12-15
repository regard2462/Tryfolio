package java.util

/**
 * Ersatz fuer java.util.LinkedHashMap mit Zugriffsreihenfolge und removeEldestEntry (Kotlin/Native hat nur eine
 * geschlossene Fassung ohne beides). Wie in Java rueckt bei accessOrder jeder Zugriff per get, put und getOrDefault
 * den Eintrag ans Ende; nach dem Einfuegen eines neuen Schluessels entscheidet removeEldestEntry ueber das Entfernen des aeltesten.
 */
open class LinkedHashMap<K, V>(@Suppress("UNUSED_PARAMETER") initialCapacity: Int, @Suppress("UNUSED_PARAMETER") loadFactor: Float, private val accessOrder: Boolean) :
    MutableMap<K, V> {

    constructor() : this(16, 0.75f, false)
    constructor(initialCapacity: Int) : this(initialCapacity, 0.75f, false)
    constructor(initialCapacity: Int, loadFactor: Float) : this(initialCapacity, loadFactor, false)
    constructor(m: Map<out K, V>) : this(16, 0.75f, false) { putAll(m) }

    private val d = kotlin.collections.LinkedHashMap<K, V>()

    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false

    override val size: Int get() = d.size
    override fun isEmpty(): Boolean = d.isEmpty()
    override fun containsKey(key: K): Boolean = d.containsKey(key)
    override fun containsValue(value: V): Boolean = d.containsValue(value)

    @Suppress("UNCHECKED_CAST")
    private fun anHinten(key: K) {
        if (accessOrder && d.containsKey(key)) { val v = d.remove(key) as V; d[key] = v }
    }

    override fun get(key: K): V? {
        val v = d[key]
        if (v != null || d.containsKey(key)) anHinten(key)
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun getOrDefault(key: K, defaultValue: V): V {
        if (!d.containsKey(key)) return defaultValue
        anHinten(key)
        return d[key] as V
    }

    override fun put(key: K, value: V): V? {
        val neu = !d.containsKey(key)
        val alt = d.put(key, value)
        if (!neu) anHinten(key)
        else {
            val aeltester = d.entries.firstOrNull()
            if (aeltester != null && removeEldestEntry(aeltester)) d.remove(aeltester.key)
        }
        return alt
    }

    override fun putAll(from: Map<out K, V>) { for ((k, v) in from) put(k, v) }
    override fun remove(key: K): V? = d.remove(key)
    override fun clear() = d.clear()

    override val keys: MutableSet<K> get() = d.keys
    override val values: MutableCollection<V> get() = d.values
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = d.entries

    override fun equals(other: Any?): Boolean = d == other
    override fun hashCode(): Int = d.hashCode()
    override fun toString(): String = d.toString()
}
