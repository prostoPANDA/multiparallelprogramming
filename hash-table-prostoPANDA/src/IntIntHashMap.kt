import kotlin.concurrent.atomics.AtomicIntArray
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.absoluteValue

/**
 * Int-to-Int hash map with open addressing and linear probes.
 * @author Подосенов Андрей
 */
@OptIn(ExperimentalAtomicApi::class)
class IntIntHashMap {
    private var core = AtomicReference(Core(INITIAL_CAPACITY))

    /**
     * Returns value for the corresponding key or zero if this key is not present.
     *
     * @param key a positive key.
     * @return value for the corresponding or zero if this key is not present.
     * @throws IllegalArgumentException if key is not positive.
     */
    operator fun get(key: Int): Int {
        require(key > 0) { "Key must be positive: $key" }
        return toValue(core.load().getInternal(key))
    }

    /**
     * Changes value for the corresponding key and returns old value or zero if key was not present.
     *
     * @param key   a positive key.
     * @param value a positive value.
     * @return old value or zero if this key was not present.
     * @throws IllegalArgumentException if key or value are not positive, or value is equal to
     * [Integer.MAX_VALUE] which is reserved.
     */
    fun put(key: Int, value: Int): Int {
        require(key > 0) { "Key must be positive: $key" }
        require(isValue(value)) { "Invalid value: $value" }
        return toValue(putAndRehashWhileNeeded(key, value))
    }

    /**
     * Removes value for the corresponding key and returns old value or zero if key was not present.
     *
     * @param key a positive key.
     * @return old value or zero if this key was not present.
     * @throws IllegalArgumentException if key is not positive.
     */
    fun remove(key: Int): Int {
        require(key > 0) { "Key must be positive: $key" }
        return toValue(putAndRehashWhileNeeded(key, DEL_VALUE))
    }

    private fun putAndRehashWhileNeeded(key: Int, value: Int): Int {
        while (true) {
            val oldCore = core.load()
            val oldValue = oldCore.putInternal(key, value)
            if (oldValue != NEEDS_REHASH) return oldValue
            val newCore = oldCore.rehash()
            while (true) {
                val curCore = core.load()
                if (curCore.capacity < newCore.capacity) {
                    if (core.compareAndSet(curCore, newCore)) break
                } else {
                    break
                }
            }
        }
    }

    private class Core(val capacity: Int) {
        // Pairs of <key, value> here, the actual
        // size of the map is twice as big.
        val map: AtomicIntArray = AtomicIntArray(2 * capacity)
        val shift: Int
        val next: AtomicReference<Core?> = AtomicReference(null)

        init {
            val mask = capacity - 1
            assert(mask > 0 && mask and capacity == 0) { "Capacity must be power of 2: $capacity" }
            shift = 32 - Integer.bitCount(mask)
        }

        private fun getPutInternalCommonPart(
            key: Int,
            value: Int? = null
        ): Int {

            var index =  index(key)
            var probes = 0

            while (true) {
                val curKey = map.loadAt(index)
                if (curKey == key) break

                if (curKey == NULL_KEY) {
                    if (value == null)
                        return NULL_VALUE
                    if (value == DEL_VALUE) return NULL_VALUE
                    if (!map.cas(index, curKey, key)) continue
                    break
                }
                if (++probes >= MAX_PROBES) return NEEDS_REHASH
                if (index == 0) index = map.size
                index -= 2
            }

            while (true) {
                var curValue = map.loadAt(index + 1)
                if (curValue == STEALED_VALUE) {
                    val nextCore = getNextCore()
                    return if (value == null) {
                        nextCore.getInternal(key)
                    } else {
                        nextCore.putInternal(key, value)
                    }
                }
                if (curValue < 0) {
                    copy(index)
                    continue
                }

                if (value == null) return curValue
                if (map.cas(index + 1, curValue, value)) return curValue
            }
        }

        fun getInternal(key: Int): Int {
            return getPutInternalCommonPart(key)
        }

        fun putInternal(key: Int, value: Int): Int {
            return getPutInternalCommonPart(key, value)
        }

        fun rehash(): Core {

            var index = 0
            val newCore = getNextCore()

            while (index < map.size) {
                val curValue = map.loadAt(index + 1)

                when {
                    isValue(curValue) -> {
                        if (!map.cas(index + 1, curValue, -curValue)) continue
                        copy(index)
                    }
                    curValue < 0 && curValue != STEALED_VALUE -> {
                        copy(index)
                    }
                    curValue == 0 || curValue == DEL_VALUE -> {
                        if (!map.cas(index + 1, curValue, STEALED_VALUE)) continue
                    }
                }
                index += 2
            }
            return newCore
        }

        /**
         * Returns an initial index in map to look for a given key.
         */
        fun index(key: Int): Int = (key * MAGIC ushr shift) * 2

        private fun AtomicIntArray.cas(index: Int, expected: Int, update: Int): Boolean {
            return this.compareAndSetAt(index, expected, update)
        }

        private fun getNextCore(): Core {
            val curNext = next.load()
            if (curNext != null) return curNext

            val newNext = Core(map.size)

            return if (next.compareAndSet(null, newNext)) {
                newNext
            } else {
                next.load()!!
            }
        }

        private fun findOrClaimSlotForCopy(key: Int, value: Int): Int {
            var core = this
            while (true) {

                var index = core.index(key)
                var probes = 0

                while (true) {
                    val curKey = core.map.loadAt(index)

                    when {
                        curKey == key -> return index
                        curKey == NULL_KEY -> {
                            if (value == DEL_VALUE) throw IllegalStateException()
                            if (core.map.cas(index, curKey, key)) return index
                        }
                        else -> {
                            probes++
                            if (probes >= MAX_PROBES) break
                            if (index == 0) index = core.map.size
                            index -= 2
                            continue
                        }
                    }
                }
                core = core.rehash()
            }
        }

        private fun copy(oldIndex: Int) {

            val keyToCopy = map.loadAt(oldIndex)
            val frozenVal = map.loadAt(oldIndex + 1)

            require(keyToCopy > 0)
            require(frozenVal < 0)

            if (frozenVal == STEALED_VALUE) return
            val valToCopy = frozenVal.absoluteValue
            var newCore = getNextCore()

            val indexInNewCore = newCore.findOrClaimSlotForCopy(keyToCopy, valToCopy)

            newCore.map.cas(indexInNewCore + 1, 0, valToCopy)
            map.cas(oldIndex + 1, frozenVal, STEALED_VALUE)
        }
    }
}

private const val MAGIC = -0x61c88647 // golden ratio
private const val INITIAL_CAPACITY = 2 // !!! DO NOT CHANGE INITIAL CAPACITY !!!
private const val MAX_PROBES = 8 // max number of probes to find an item
private const val NULL_KEY = 0 // missing key (initial value)
private const val NULL_VALUE = 0 // missing value (initial value)
private const val DEL_VALUE = Int.MAX_VALUE // mark for removed value
private const val NEEDS_REHASH = -1 // returned by `putInternal` to indicate that rehash is needed
private const val STEALED_VALUE = Int.MIN_VALUE // mark for stolen value

// Checks is the value is in the range of allowed values
private fun isValue(value: Int): Boolean = value in (1 until DEL_VALUE)

// Converts internal value to the public results of the methods
private fun toValue(value: Int): Int = if (isValue(value)) value else 0