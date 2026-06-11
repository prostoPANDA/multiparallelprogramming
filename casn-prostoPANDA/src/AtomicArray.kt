import kotlin.concurrent.atomics.*

/**
 * AtomicArray with practical lock-free implementation of CAS and CAS2 operations
 * based on paper by Timothy L. Harris, Keir Fraser and Ian A. Pratt:
 * [A Practical Multi-Word Compare-and-Swap Operation](https://www.cl.cam.ac.uk/research/srg/netos/papers/2002-casn.pdf).
 *
 * @author Подосенов Андрей
 */
@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalAtomicApi::class)
class AtomicArray<E>(size: Int, initialValue: E) {

    private val array = atomicArrayOfNulls<Any>(size)

    init {
        for (i in 0 until size) array[i] = initialValue
    }

    private operator fun <T> kotlin.concurrent.atomics.AtomicArray<T>.get(index: Int) =
        loadAt(index)

    private operator fun <T> kotlin.concurrent.atomics.AtomicArray<T>.set(index: Int, value: T) {
        storeAt(index, value)
    }

    fun get(index: Int): E {
        while (true) {
            when (val value = array[index]) {
                is Descriptor -> value.proceed()
                else -> return value as E
            }
        }
    }

    fun set(index: Int, value: E) {
        while (true) {
            when (val curValue = array[index]) {
                is Descriptor -> curValue.proceed()
                else -> if (array.compareAndSetAt(index, curValue, value)) return
            }
        }
    }

    fun cas(index: Int, expected: E, update: E) =
        myCas(index, expected, update as Any)

    fun cas2(
        index1: Int, expected1: E, update1: E,
        index2: Int, expected2: E, update2: E
    ): Boolean {

        if (index1 == index2) {
            if (expected1 == expected2)
                return cas(index2, expected2, update2)
            return false
        }

        var first = Triple<Int, E, E>(index1, expected1, update1)
        var second = Triple<Int, E, E>(index2, expected2, update2)
        if (index1 > index2)
            first = second.also { second = first }

        val descriptor = CAS2Descriptor(
            first.first, first.second, first.third,
            second.first, second.second, second.third
        )

        if (myCas(first.first, first.second, descriptor)) {
            descriptor.proceed()
            return descriptor.status.load() == Status.SUCCESS
        }
        return false
    }


    private fun myCas(index: Int, expected: E, update: Any): Boolean {
        while (true) {
            if (get(index) != expected)
                return false
            if (array.compareAndSetAt(index, expected, update))
                return true
        }
    }

    private fun doubleCompareSingleSet(
        index: Int, expected: E, update: CAS2Descriptor
    ) {
        val descriptor = DCSSDescriptor(index, expected, update)

        while (true) {
            val value = array[index]
            if (value is Descriptor) {
                if (value === update) return
                value.proceed()
                continue
            }

            if (value != expected) return
            if (array.compareAndSetAt(index, expected, descriptor)) {
                descriptor.proceed()
                return
            }
        }
    }

    private interface Descriptor {
        fun proceed()
    }

    private inner class CAS2Descriptor(
        val index1: Int, val expected1: E, val update1: E,
        val index2: Int, val expected2: E, val update2: E
    ): Descriptor {

        val status = AtomicReference<Status>(Status.UNDECIDED)

        override fun proceed() {
            doubleCompareSingleSet(index2, expected2, this)

            if (array[index2] === this) {
                status.compareAndSet(Status.UNDECIDED, Status.SUCCESS)
                array.compareAndSetAt(index1, this, update1)
                array.compareAndSetAt(index2, this, update2)
            } else {
                status.compareAndSet(Status.UNDECIDED, Status.FAIL)
                array.compareAndSetAt(index1, this, expected1)
                array.compareAndSetAt(index2, this, expected2)
            }
        }
    }

    private inner class DCSSDescriptor(
        val index: Int, val expected: E, val update: CAS2Descriptor
    ): Descriptor {
        override fun proceed() {
            var value: Any? = expected
            if (update.status.load() == Status.UNDECIDED) {
                value = update
            }
            array.compareAndSetAt(index, this, value)
        }
    }

    private enum class Status {
        UNDECIDED,
        FAIL,
        SUCCESS
    }
}