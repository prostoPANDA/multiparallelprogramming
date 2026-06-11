import java.util.concurrent.atomic.*

/**
 * @author Подосенов Андрей
 */
class FAABasedQueue<E> : Queue<E> {

    private val enqIdx = AtomicLong(0)
    private val deqIdx = AtomicLong(0)
    private val infiniteArray = SegmentQueue()

    override fun enqueue(element: E) {
        while (true) {
            val curTail: Segment = infiniteArray.tail.get()
            val index: Long = enqIdx.getAndIncrement()
            val segment: Segment = infiniteArray.findSegment(curTail, index / SEGMENT_SIZE)
            infiniteArray.moveTail(segment)

            if (segment.cells.compareAndSet((index % SEGMENT_SIZE).toInt(), null, element))
                return
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun dequeue(): E? {
        while (true) {
            val deqShot: Long = deqIdx.get()
            val enqShot: Long = enqIdx.get()
            if (deqShot >= enqShot) return null

            val curHead: Segment = infiniteArray.head.get()
            val index: Long = deqIdx.getAndIncrement()
            val segment: Segment = infiniteArray.findSegment(curHead, index / SEGMENT_SIZE)
            infiniteArray.moveHead(segment)

            val modIndex: Int = (index % SEGMENT_SIZE).toInt()
            if (segment.cells.compareAndSet(modIndex, null, POISONED))
                continue
            return segment.cells.getAndSet(modIndex, null) as E
        }
    }

    private class SegmentQueue() {

        private val trash: Segment = Segment(0)
        val tail: AtomicReference<Segment> = AtomicReference(trash)
        val head: AtomicReference<Segment> = AtomicReference(trash)

        fun findSegment(start: Segment, id: Long): Segment {
            var cur = start
            while (cur.id != id) {
                val next = cur.next.get()
                if (next == null) {
                    val newSegment = Segment(cur.id + 1)
                    cur.next.compareAndSet(null, newSegment)
                }
                cur = cur.next.get()!!
            }
            return cur
        }

        fun moveHead(s: Segment) {
            val curHead = head.get()
            if (curHead.id < s.id)
                head.compareAndSet(curHead, s)
        }

        fun moveTail(s: Segment) {
            val curTail = tail.get()
            if (curTail.id < s.id) {
                tail.compareAndSet(curTail, s)
            }
        }
    }
}

private class Segment(val id: Long) {
    val next = AtomicReference<Segment?>(null)
    val cells = AtomicReferenceArray<Any?>(SEGMENT_SIZE)
}

private const val SEGMENT_SIZE = 2
private val POISONED = Any()
