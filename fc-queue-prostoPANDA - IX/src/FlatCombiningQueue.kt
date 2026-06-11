import java.util.concurrent.*
import java.util.concurrent.atomic.*

/**
 * @author Подосенов Андрей
 */
class FlatCombiningQueue<E> : Queue<E> {
    private val queue = ArrayDeque<E>() // sequential queue
    private val combinerLock = AtomicBoolean(false) // unlocked initially
    private val tasksForCombiner = AtomicReferenceArray<Any?>(TASKS_FOR_COMBINER_SIZE)

    override fun enqueue(element: E) {
        combine(element) {
            queue.addLast(element)
        }
    }

    override fun dequeue(): E? {
         return combine(Dequeue) {
             queue.removeFirstOrNull()
         }
    }

    @Suppress("UNCHECKED_CAST")
    private fun combine(element: Any?, task: () -> Any?): E? {
        var slot = -1
        var registered = false
        while (true) {
            if (combinerLock.compareAndSet(false, true)) {
                for (i in 0 until TASKS_FOR_COMBINER_SIZE) {
                    val cur = tasksForCombiner[i]
                    when(cur) {
                        is Dequeue -> tasksForCombiner[i] = Result(queue.removeFirstOrNull())
                        is Result<*>, null -> continue
                        else -> tasksForCombiner[i] = Result(queue.addLast(cur as E))
                    }
                }
                return if (registered) {
                    (tasksForCombiner.getAndSet(slot, null) as Result<*>).value as E
                } else {
                    task() as E
                }.also {
                    combinerLock.set(false)
                }
            }
            if (registered) {
                val res = tasksForCombiner[slot]
                if (res is Result<*>) {
                    tasksForCombiner[slot] = null
                    return res.value as E
                }
            } else {
                slot = randomCellIndex()
                if (tasksForCombiner.compareAndSet(slot, null, element))
                    registered = true
            }
        }
    }

    private fun randomCellIndex(): Int =
        ThreadLocalRandom.current().nextInt(tasksForCombiner.length())
}

private const val TASKS_FOR_COMBINER_SIZE = 3 // Do not change this constant!

private object Dequeue

private class Result<V>(
    val value: V
)
