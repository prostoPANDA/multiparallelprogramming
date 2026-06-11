/**
 * @author Подосенов Андрей
 */
class Solution: MonotonicClock {

    private var c11 by RegularInt(0)
    private var c12 by RegularInt(0)

    private var c03 by RegularInt(0)

    private var c22 by RegularInt(0)
    private var c21 by RegularInt(0)


    override fun write(time: Time) {
        c21 = time.d1
        c22 = time.d2

        c03 = time.d3

        c12 = c22
        c11 = c21
    }

    override fun read(): Time {
        val r11 = c11
        val r12 = c12

        val r03 = c03

        val r22 = c22
        val r21 = c21

        if (r11 == r21) {
            if (r12 == r22) {
                return Time(r21, r22, r03)
            }
            return Time(r21, r22, 0)
        }
        return Time(r21, 0, 0)
    }
}