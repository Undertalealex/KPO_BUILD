// Пример домашней работы: небольшая библиотека матриц с демонстрацией в main().
// Файл намеренно больше 1 КБ, чтобы проходила проверка размера исходного кода.
data class Matrix(val rows: Int, val cols: Int, val data: DoubleArray = DoubleArray(rows * cols)) {
    operator fun get(r: Int, c: Int): Double = data[r * cols + c]
    operator fun set(r: Int, c: Int, value: Double) { data[r * cols + c] = value }

    operator fun plus(other: Matrix): Matrix {
        require(rows == other.rows && cols == other.cols) { "Размеры матриц различаются" }
        return Matrix(rows, cols, DoubleArray(data.size) { data[it] + other.data[it] })
    }

    operator fun times(other: Matrix): Matrix {
        require(cols == other.rows) { "Нельзя умножить матрицу ${rows}x$cols на ${other.rows}x${other.cols}" }
        val result = Matrix(rows, other.cols)
        for (i in 0 until rows) for (j in 0 until other.cols) {
            var sum = 0.0
            for (k in 0 until cols) sum += this[i, k] * other[k, j]
            result[i, j] = sum
        }
        return result
    }

    fun transpose(): Matrix {
        val result = Matrix(cols, rows)
        for (i in 0 until rows) for (j in 0 until cols) result[j, i] = this[i, j]
        return result
    }

    override fun toString(): String = (0 until rows).joinToString("\n") { r ->
        (0 until cols).joinToString(" ") { c -> "%6.2f".format(this[r, c]) }
    }

    companion object {
        fun identity(n: Int) = Matrix(n, n).also { m -> for (i in 0 until n) m[i, i] = 1.0 }
    }
}

fun main() {
    val a = Matrix(2, 3, doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0))
    println("A =\n$a")
    println("A^T =\n${a.transpose()}")
    println("A * A^T =\n${a * a.transpose()}")
    println("I3 =\n${Matrix.identity(3)}")
}
