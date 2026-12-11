package app.kaizen.source

/**
 * Huella perceptual (dHash 8×8) de una carátula, para reconocer la misma imagen aunque sea de menor calidad. Medida con `tools/audit/caratulas.py` (150 series, 11-dic-2026):
 * con [MAX_DIFFERENT] reconoce 112 de las suyas, ninguna al azar y 2 de 107 de nombre parecido; por eso solo es una prueba a favor, nunca en contra.
 */
internal object CoverHash {
    /** Bits distintos (de 64) que aún cuentan como la misma imagen. */
    private const val MAX_DIFFERENT = 9
    /** Con menos bits encendidos (o apagados) la imagen es casi lisa (un hueco «sin carátula») y no prueba nada. */
    private const val MIN_DETAIL = 5

    /** La huella de [pixels] (ARGB, por filas) de [width]×[height], mirando el centro con la proporción 2:3 de un cartel; null si es demasiado pequeña. */
    fun of(pixels: IntArray, width: Int, height: Int): Long? {
        val useWidth = minOf(width, height * 2 / 3)
        val useHeight = minOf(height, useWidth * 3 / 2)
        if (useWidth < 9 || useHeight < 8) return null
        val left = (width - useWidth) / 2
        val top = (height - useHeight) / 2
        // El gris medio de cada una de las 9×8 celdas.
        fun cell(column: Int, row: Int): Long {
            var sum = 0L
            var count = 0
            for (y in top + row * useHeight / 8 until top + (row + 1) * useHeight / 8) for (x in left + column * useWidth / 9 until left + (column + 1) * useWidth / 9) {
                val p = pixels[y * width + x]
                sum += (299 * (p shr 16 and 0xFF) + 587 * (p shr 8 and 0xFF) + 114 * (p and 0xFF)) / 1000
                count++
            }
            return sum / count
        }
        var bits = 0L
        for (row in 0 until 8) {
            var previous = cell(0, row)
            for (column in 1..8) {
                val next = cell(column, row)
                bits = bits shl 1 or (if (previous > next) 1L else 0L)
                previous = next
            }
        }
        return bits
    }

    fun same(a: Long, b: Long): Boolean = detailed(a) && detailed(b) && java.lang.Long.bitCount(a xor b) <= MAX_DIFFERENT

    /** Los bits que difieren de media dos imágenes sin relación (la mitad de 64): ahí el parecido es 0. */
    private const val UNRELATED = 32

    /** Cuánto se parecen dos huellas, de 0 a 100, para enseñarlo (decide [same]); null con una imagen casi lisa. */
    fun similarity(a: Long, b: Long): Int? =
        if (detailed(a) && detailed(b)) (UNRELATED - java.lang.Long.bitCount(a xor b)).coerceAtLeast(0) * 100 / UNRELATED else null

    private fun detailed(hash: Long) = java.lang.Long.bitCount(hash) in MIN_DETAIL..64 - MIN_DETAIL
}
