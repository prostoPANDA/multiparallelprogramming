import java.util.concurrent.atomic.*

/**
 * @author Подосенов Андрей
 */
class Solution(val env: Environment) : Lock<Solution.Node> {

    private val tail = AtomicReference<Node?>(null)

    override fun lock(): Node {
        val my = Node()
        val previous = tail.getAndSet(my)
        if (previous != null) {
            previous.nextNode.value = my
            while (my.isLocked.value) {
                env.park()
            }
        }
        return my
    }

    override fun unlock(node: Node) {
        val nextNode = node.nextNode
        if (nextNode.value == null) {
            if (tail.compareAndSet(node, null)) {
                return
            }
            while (nextNode.value == null);
        }
        val nextNodeValue: Node = nextNode.value!!
        nextNodeValue.isLocked.value = false
        env.unpark(nextNodeValue.threadId)
    }

    class Node {
        val threadId = Thread.currentThread()
        val isLocked = AtomicReference<Boolean>(true)
        val nextNode = AtomicReference<Node?>(null)
    }
}