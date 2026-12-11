package app.kaizen.source

/**
 * Huella perceptual (dHash 8×8) de una carátula, para reconocer la misma imagen aunque sea de menor calidad, lleve marco u otra franja con el título. Medida con `tools/audit/caratulas.py`
 * (300 series, 11-dic-2026): con [MAX_DIFFERENT] la imagen entera reconoce 223 de las suyas y con los recortes 232, ninguna al azar y 2 de 214 de nombre parecido (igual que sin recortes).
 * Como no reconoce una de cada cuatro, una carátula que no coincide resta como mucho [MAX_PENALTY] y nunca descarta sola.
 */
internal object CoverHash {
    /** Bits distintos (de 64) que aún cuentan como la misma imagen. */
    private const val MAX_DIFFERENT = 9
    /** Con menos bits encendidos (o apagados) la imagen es casi lisa (un hueco «sin carátula») y no prueba nada. */
    private const val MIN_DETAIL = 5
    /** Lo más que resta del parecido una carátula distinta (decidido por el usuario el 11-dic-2026). */
    private const val MAX_PENALTY = 0.10
    /** Los bits que difieren de media dos imágenes sin relación (la mitad de 64): ahí se resta el máximo. */
    private const val UNRELATED = 32

    /** La huella de la imagen entera y de sus recortes: sin un borde del 4 % o del 8 % y sin la franja de abajo del 15 % o del 25 %. Un recorte demasiado pequeño queda a null. */
    class Print(val full: Long, val border4: Long?, val border8: Long?, val strip15: Long?, val strip25: Long?)

    /** Las huellas de [pixels] (ARGB, por filas) de [width]×[height]; null si es demasiado pequeña. */
    fun prints(pixels: IntArray, width: Int, height: Int): Print? {
        val full = of(pixels, width, height) ?: return null
        return Print(full, of(pixels, width, height, border = 0.04), of(pixels, width, height, border = 0.08), of(pixels, width, height, bottom = 0.15), of(pixels, width, height, bottom = 0.25))
    }

    /**
     * La huella de [pixels], quitando antes [border] de cada lado y [bottom] más de abajo, y mirando el centro de lo que queda con la proporción 2:3 de un cartel; null si es demasiado pequeño.
     */
    fun of(pixels: IntArray, width: Int, height: Int, border: Double = 0.0, bottom: Double = 0.0): Long? {
        val fromX = (width * border).toInt()
        val fromY = (height * border).toInt()
        val regionWidth = width - 2 * fromX
        val regionHeight = height - fromY - (height * (border + bottom)).toInt()
        val useWidth = minOf(regionWidth, regionHeight * 2 / 3)
        val useHeight = minOf(regionHeight, useWidth * 3 / 2)
        if (useWidth < 9 || useHeight < 8) return null
        val left = fromX + (regionWidth - useWidth) / 2
        val top = fromY + (regionHeight - useHeight) / 2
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

    fun same(a: Long, b: Long): Boolean = detailed(a) && detailed(b) && different(a, b) <= MAX_DIFFERENT

    /** Si es la misma imagen: entera, una con marco y la otra sin él, o las dos sin la franja de abajo. */
    fun same(a: Print, b: Print): Boolean {
        fun pair(x: Long?, y: Long?) = x != null && y != null && same(x, y)
        return pair(a.full, b.full) || pair(a.full, b.border4) || pair(a.border4, b.full) || pair(a.full, b.border8) || pair(a.border8, b.full) ||
            pair(a.strip15, b.strip15) || pair(a.strip25, b.strip25)
    }

    /** Lo que resta del parecido (0 a [MAX_PENALTY]): nada si es la misma imagen y, si no, más cuanto más difieren enteras; null con una imagen casi lisa, que no dice nada. */
    fun penalty(a: Print, b: Print): Double? = when {
        same(a, b) -> 0.0
        detailed(a.full) && detailed(b.full) -> MAX_PENALTY * minOf(different(a.full, b.full), UNRELATED) / UNRELATED
        else -> null
    }

    private fun different(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)

    private fun detailed(hash: Long) = java.lang.Long.bitCount(hash) in MIN_DETAIL..64 - MIN_DETAIL
}
