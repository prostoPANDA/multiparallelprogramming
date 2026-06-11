import java.util.concurrent.atomic.*
import kotlin.math.*

/**
 * @author Подосенов Андрей
 */
class FAABasedQueueSimplified<E> : Queue<E> {
    private val infiniteArray = AtomicReferenceArray<Any?>(1024)
    private val enqIdx = AtomicLong(0)
    private val deqIdx = AtomicLong(0)

    override fun enqueue(element: E) {
        while (true) {
            val i: Int = enqIdx.getAndIncrement().toInt()
            if (infiniteArray.compareAndSet(i, null, element))
                return
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun dequeue(): E? {
        while (true) {
            val deqShot: Long = deqIdx.get()
            val enqShot: Long = enqIdx.get()
            if (deqShot >= enqShot) return null

            val i: Int = deqIdx.getAndIncrement().toInt()
            if (infiniteArray.compareAndSet(i, null, POISONED))
                continue
            return infiniteArray.getAndSet(i, POISONED) as E
        }
    }

    override fun validate() {
        for (i in 0 until min(deqIdx.get().toInt(), enqIdx.get().toInt())) {
            check(infiniteArray[i] == null || infiniteArray[i] == POISONED) {
                "`infiniteArray[$i]` must be `null` or `POISONED` with `deqIdx = ${deqIdx.get()}` at the end of the execution"
            }
        }
        for (i in max(deqIdx.get().toInt(), enqIdx.get().toInt()) until infiniteArray.length()) {
            check(infiniteArray[i] == null || infiniteArray[i] == POISONED) {
                "`infiniteArray[$i]` must be `null` or `POISONED` with `enqIdx = ${enqIdx.get()}` at the end of the execution"
            }
        }
    }
}

private val POISONED = Any()
