import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock

/**
 * Bank implementation.
 *
 * @author Подосенов Андрей
 */
class BankImpl(n: Int) : Bank {

    private val accounts: Array<Account> = Array(n) { Account() }

    override val accountsCount: Int
        get() = accounts.size


    override fun amount(id: Int): Long {
        val account: Account = accounts[id]
        account.lock.readLock().withLock {
            return account.amount
        }
    }

    override val totalAmount: Long
        get() {
            accounts.forEach { it.lock.readLock().lock() }
            try {
                return accounts.sumOf { it.amount }
            } finally {
                accounts.reversed().forEach { it.lock.readLock().unlock() }
            }
        }

    override fun deposit(id: Int, amount: Long): Long {
        require(amount > 0) { "Invalid amount: $amount" }
        val account: Account = accounts[id]
        account.lock.writeLock().withLock {
            check(amount <= Bank.MAX_AMOUNT && account.amount + amount <= Bank.MAX_AMOUNT) { "Overflow" }
            account.amount += amount
            return account.amount
        }
    }

    override fun withdraw(id: Int, amount: Long): Long {
        require(amount > 0) { "Invalid amount: $amount" }
        val account: Account = accounts[id]
        account.lock.writeLock().withLock {
            check(account.amount - amount >= 0) { "Underflow" }
            account.amount -= amount
            return account.amount
        }
    }

    override fun transfer(fromId: Int, toId: Int, amount: Long) {
        require(amount > 0) { "Invalid amount: $amount" }
        require(fromId != toId) { "fromId == toId" }

        val from: Account = accounts[fromId]
        val to: Account = accounts[toId]
        var lockFirst: ReentrantReadWriteLock = from.lock
        var lockLast: ReentrantReadWriteLock = to.lock
        if (fromId > toId) {
            lockFirst = lockLast.also { lockLast = lockFirst }
        }

        lockFirst.writeLock().withLock {
            lockLast.writeLock().withLock {
                check(amount <= from.amount) { "Underflow" }
                check(amount <= Bank.MAX_AMOUNT && to.amount + amount <= Bank.MAX_AMOUNT) { "Overflow" }
                from.amount -= amount
                to.amount += amount
            }
        }
    }

    override fun consolidate(fromIds: List<Int>, toId: Int) {
        require(fromIds.isNotEmpty()) { "empty fromIds" }
        require(fromIds.distinct() == fromIds) { "duplicates in fromIds" }
        require(toId !in fromIds) { "toId in fromIds" }

        val fromList: List<Account> = fromIds.map { accounts[it] }
        val lockList = (fromIds + toId).sorted().map { accounts[it].lock }
        val to: Account = accounts[toId]

        lockList.forEach { it.writeLock().lock() }
        try {
            val amount: Long = fromList.sumOf { it.amount }
            check(to.amount + amount <= Bank.MAX_AMOUNT) { "Overflow" }
            for (from in fromList) from.amount = 0
            to.amount += amount
        } finally {
            lockList.reversed().forEach { it.writeLock().unlock() }
        }
    }

    /**
     * Private account data structure.
     */
    class Account {
        /**
         * Amount of funds in this account.
         */
        var amount: Long = 0

        /**
         * Lock to guarantee thread safety
         */
        val lock: ReentrantReadWriteLock = ReentrantReadWriteLock()
    }
}