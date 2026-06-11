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

    //        while (true) {
//            val oldValue = core.putInternal(key, value)
//            if (oldValue != NEEDS_REHASH) return oldValue
//            core = core.rehash()
//        }

        while (true) {
            val oldCore = core.load()
            val oldValue = oldCore.putInternal(key, value)
            if (oldValue != NEEDS_REHASH) return oldValue
            val newCore = oldCore.rehash()
            while (true) {
                val curCore = core.load()
                if (curCore.capacity < newCore.capacity)
                    if (!core.compareAndSet(curCore, newCore))
                        continue
                break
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

        fun getInternal(key: Int): Int {

//            var index = index(key)
//            var probes = 0
//            while (map[index] != key) { // optimize for successful lookup
//                if (map[index] == NULL_KEY) return NULL_VALUE // not found -- no value
//                if (++probes >= MAX_PROBES) return NULL_VALUE
//                if (index == 0) index = map.size
//                index -= 2
//            }
//            // found key -- return value
//            return map[index + 1]
//
//

            var index = index(key)
            var probes = 0

            while (true) {
                val curKey = map.loadAt(index)
                if (curKey == key) break

                if (curKey == NULL_KEY) return NULL_VALUE
                if (++probes >= MAX_PROBES) return NULL_VALUE
                if (index == 0) index = map.size
                index -= 2
            }

            while (true) {
                val curValue = map.loadAt(index + 1)

                if (curValue == STOLEN_VALUE) return getNextCore().getInternal(key)
                if (curValue < 0) {
                    completeCopy(index)
                    continue
                }

                return curValue
            }

        }

        fun putInternal(key: Int, value: Int): Int {

//            var index = index(key)
//            var probes = 0
//            while (map[index] != key) { // optimize for successful lookup
//                if (map[index] == NULL_KEY) {
//                    // not found -- claim this slot
//                    if (value == DEL_VALUE) return NULL_VALUE // remove of missing item, no need to claim slot
//                    map[index] = key
//                    break
//                }
//                if (++probes >= MAX_PROBES) return NEEDS_REHASH
//                if (index == 0) index = map.size
//                index -= 2
//            }
//            // found key -- update value
//            val oldValue = map[index + 1]
//            map[index + 1] = value
//            return oldValue

            var index = index(key)
            var probes = 0

            while (true) {
                var curKey = map.loadAt(index)
                if (curKey == key) break

                if (curKey == NULL_KEY) {
                    if (value == DEL_VALUE) return NULL_VALUE
                    if (!map.compareAndSetAt(index, curKey, key)) continue
                    break
                }
                if (++probes >= MAX_PROBES) return NEEDS_REHASH
                if (index == 0) index = map.size
                index -= 2
            }

            while (true) {
                val curValue = map.loadAt(index + 1)

                if (curValue == STOLEN_VALUE) return getNextCore().putInternal(key, value)
                if (curValue < 0) {
                    completeCopy(index)
                    continue
                }

                if (map.compareAndSetAt(index + 1, curValue, value)) return curValue
            }

        }

        fun rehash(): Core {

//            val newCore = Core(map.size) // map.length is twice the current capacity
//            var index = 0
//            while (index < map.size) {
//                if (isValue(map[index + 1])) {
//                    val result = newCore.putInternal(map[index], map[index + 1])
//                    assert(result == 0) { "Unexpected result during rehash: $result" }
//                }
//                index += 2
//            }
//            return newCore

            var index = 0
            val newCore = getNextCore()

            while (index < map.size) {
                val curValue = map.loadAt(index + 1)
                if (isValue(curValue)) {
                    if (!map.compareAndSetAt(index + 1, curValue, -curValue)) continue
                    completeCopy(index)
                } else if (curValue < 0 && curValue != STOLEN_VALUE) {
                    completeCopy(index)
                } else if (curValue == 0 || curValue == DEL_VALUE) {
                    if (!map.compareAndSetAt(index + 1, curValue, STOLEN_VALUE)) continue
                }
                index += 2
            }
            return newCore

        }

        /**
         * Returns an initial index in map to look for a given key.
         */
        fun index(key: Int): Int = (key * MAGIC ushr shift) * 2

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

        private fun completeCopy(oldIndex: Int) {
            val keyToCopy = map.loadAt(oldIndex)
            val frozenVal = map.loadAt(oldIndex + 1)

            require(keyToCopy > 0) { "WTF? $keyToCopy $frozenVal" }
            require(frozenVal < 0) { "WTF?" }

            if (frozenVal == STOLEN_VALUE) return
            val valToCopy = frozenVal.absoluteValue
            var newCore = getNextCore()

            var index: Int
            claimed@ while (true) {
                index = newCore.index(keyToCopy)
                var probes = 0
                while (true) {
                    val curKey = newCore.map.loadAt(index)
                    if (curKey == keyToCopy) break@claimed

                    if (curKey == NULL_KEY) {
                        if (valToCopy == DEL_VALUE) throw IllegalStateException()
                        if (!newCore.map.compareAndSetAt(index, curKey, keyToCopy)) continue
                        break@claimed
                    }

                    if (++probes >= MAX_PROBES) break
                    if (index == 0) index = newCore.map.size
                    index -= 2
                }

                newCore = newCore.rehash()
            }
            newCore.map.compareAndSetAt(index + 1, 0, valToCopy)
            this.map.compareAndSetAt(oldIndex + 1, frozenVal, STOLEN_VALUE)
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
private const val STOLEN_VALUE = Int.MIN_VALUE

// Checks is the value is in the range of allowed values
private fun isValue(value: Int): Boolean = value in (1 until DEL_VALUE)

// Converts internal value to the public results of the methods
private fun toValue(value: Int): Int = if (isValue(value)) value else 0