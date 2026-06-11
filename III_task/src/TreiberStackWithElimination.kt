import java.util.concurrent.atomic.*

/**
 * @author Подосенов Андрей
 */
open class TreiberStackWithElimination<E> : Stack<E> {
    private val stack = TreiberStack<E>()
    
    private val rendezvousSlots = AtomicReferenceArray<Any?>(ELIMINATION_ARRAY_SIZE)

    override fun push(element: E) {
        if (tryPushWithElimination(element)) return
        stack.push(element)
    }

    protected open fun tryPushWithElimination(element: E): Boolean {

        val randomIndex = (0 until ELIMINATION_ARRAY_SIZE).random()

        if (rendezvousSlots.compareAndSet(randomIndex, CELL_STATE_EMPTY, element)) {
            repeat(ELIMINATION_WAIT_CYCLES) {
                if (rendezvousSlots.compareAndSet(randomIndex, CELL_STATE_RETRIEVED, CELL_STATE_EMPTY)) {
                    return true
                }
            }

            while (true) {
                if (rendezvousSlots.compareAndSet(randomIndex, element, CELL_STATE_EMPTY)) {
                    return false
                }
                if (rendezvousSlots.compareAndSet(randomIndex, CELL_STATE_RETRIEVED, CELL_STATE_EMPTY)) {
                    return true
                }
            }
        }

        return false
    }

    override fun pop(): E? = tryPopWithElimination() ?: stack.pop()

    @Suppress("UNCHECKED_CAST")
    private fun tryPopWithElimination(): E? {

        val randomIndex = (0 until ELIMINATION_ARRAY_SIZE).random()
        val currentState = rendezvousSlots.get(randomIndex)

        if (
            currentState != CELL_STATE_EMPTY &&
            currentState != CELL_STATE_RETRIEVED &&
            rendezvousSlots.compareAndSet(randomIndex, currentState, CELL_STATE_RETRIEVED)
            ) {
            return currentState as E
        }

        return null
    }

    companion object {
        private const val ELIMINATION_ARRAY_SIZE = 3 // Do not change!
        private const val ELIMINATION_WAIT_CYCLES = 1 // Do not change!

        // Initially, all cells are in EMPTY state.
        private val CELL_STATE_EMPTY = null

        // `tryPopElimination()` moves the cell state
        // to `RETRIEVED` if the cell contains an element.
        private val CELL_STATE_RETRIEVED = Any()
    }
}
