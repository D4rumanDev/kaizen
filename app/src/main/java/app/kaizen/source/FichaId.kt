package app.kaizen.source

import java.security.MessageDigest

/**
 * Id de una ficha (`fuente:slug`), igual en todos los equipos: no hay contador ni libro de ids que traducir.
 *
 * Versión 1, congelada (cambiar la entrada cambiaría todos los ids): SHA-256 de los bytes UTF-8 de `fuente` + 0x00 + `slug` tal cual
 * (sin normalizar), los 8 primeros bytes como entero de 64 bits en orden de red y el bit de signo a 0. Son 63 bits y siempre `> 0`,
 * porque el resto del código toma `0` por «sin id» y exige `seriesId > 0`.
 *
 * En ficheros, el id va como 16 caracteres hexadecimales en minúscula (un número JSON no representa 64 bits); en registros, los 8 primeros.
 */
object FichaId {
    const val VERSION = 1
    const val HEX_LENGTH = 16

    /** Carácter que se añade al slug para desempatar una colisión (muy improbable: ~2e-11 con 28 000 fichas). */
    private const val SALT = "\u0001"

    fun of(fuente: String, slug: String): Long {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(fuente.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(slug.toByteArray(Charsets.UTF_8))
        val head = digest.digest()
        var id = 0L
        for (i in 0 until 8) id = (id shl 8) or (head[i].toLong() and 0xff)
        return id and Long.MAX_VALUE
    }

    fun hex(id: Long): String = String.format("%016x", id)

    /** El id que dice [hex], o null si no son exactamente 16 hexadecimales en minúscula de un id válido (`> 0`). */
    fun parse(hex: String): Long? {
        if (hex.length != HEX_LENGTH || !hex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return java.lang.Long.parseUnsignedLong(hex, 16).takeIf { it > 0 }
    }

    /** Pares de fichas distintas que reciben el mismo id con [idOf]; cada par va ordenado por (fuente, slug). Vacío en datos reales. */
    fun collisions(
        fichas: Collection<Pair<String, String>>,
        idOf: (String, String) -> Long = ::of
    ): List<Pair<Pair<String, String>, Pair<String, String>>> {
        val result = ArrayList<Pair<Pair<String, String>, Pair<String, String>>>()
        for (group in fichas.distinct().sortedWith(ORDER).groupBy { idOf(it.first, it.second) }.values.filter { it.size > 1 })
            for (i in 1 until group.size) result += group[0] to group[i]
        return result.sortedWith(compareBy({ it.first.first }, { it.first.second }, { it.second.first }, { it.second.second }))
    }

    /**
     * El id de cada ficha. Si dos fichas chocan, la menor por (fuente, slug) conserva el suyo y las demás reciben el de su slug con la sal
     * añadida las veces que haga falta: el resultado no depende del orden en que lleguen las fichas.
     */
    fun assign(fichas: Collection<Pair<String, String>>, idOf: (String, String) -> Long = ::of): Map<Pair<String, String>, Long> {
        val taken = HashSet<Long>()
        val result = LinkedHashMap<Pair<String, String>, Long>()
        for (ficha in fichas.distinct().sortedWith(ORDER)) {
            var salted = ficha.second
            var id = idOf(ficha.first, salted)
            while (!taken.add(id)) {
                salted += SALT
                id = idOf(ficha.first, salted)
            }
            result[ficha] = id
        }
        return result
    }

    private val ORDER = compareBy<Pair<String, String>>({ it.first }, { it.second })
}
