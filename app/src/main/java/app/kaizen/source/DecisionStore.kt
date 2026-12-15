package app.kaizen.source

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Una decisión del usuario sobre un anime de una ficha, tal como se guarda en `user-db` (ver [DecisionRecord]). La clave incluye el [veredicto] para que un «sí» y un «no»
 * contrarios sobre el mismo anime convivan y se resuelvan al leer ([DecisionRules]). La fila con veredicto [DecisionStore.REVISAR] (anime 0) es solo local: marca una ficha
 * que debe decidir el usuario y no es una decisión (no viaja).
 */
@Entity(tableName = "DecisionRow", primaryKeys = ["fuente", "slug", "anilistId", "veredicto"], indices = [Index("fuente", "slug")])
data class DecisionRow(
    val fuente: String,
    val slug: String,
    val anilistId: Long,
    val veredicto: String,
    val fecha: Long,
    val fiable: Boolean,
    val vista: Long
)

/** Las consultas de la tabla [DecisionRow]. No se usa directamente: la app pasa por [DecisionStore]. */
@Dao
interface DecisionRowDao {
    @Query("SELECT * FROM DecisionRow WHERE veredicto != 'REVISAR'")
    fun all(): List<DecisionRow>

    @Query("SELECT * FROM DecisionRow WHERE fuente = :fuente AND slug = :slug AND veredicto != 'REVISAR'")
    fun forFicha(fuente: String, slug: String): List<DecisionRow>

    @Query("SELECT * FROM DecisionRow WHERE fuente = :fuente AND slug = :slug AND anilistId = :anilistId AND veredicto = :veredicto")
    fun get(fuente: String, slug: String, anilistId: Long, veredicto: String): DecisionRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(row: DecisionRow)

    @Query("SELECT EXISTS(SELECT 1 FROM DecisionRow WHERE fuente = :fuente AND slug = :slug AND veredicto = 'REVISAR')")
    fun needsDecision(fuente: String, slug: String): Boolean

    @Query("DELETE FROM DecisionRow WHERE fuente = :fuente AND slug = :slug AND veredicto = 'REVISAR'")
    fun clearNeedsDecision(fuente: String, slug: String)
}

/**
 * Las decisiones del usuario guardadas en este equipo (las propias y las recibidas de otros). Guarda sin cambiar la fecha de decisión ni rebajar su fiabilidad, y fija la hora de
 * vista una sola vez por decisión. [inTransaction] es la transacción de `user-db`.
 */
internal class DecisionStore(
    private val dao: DecisionRowDao,
    private val inTransaction: (() -> Unit) -> Unit
) {
    fun all(): List<DecisionRecord> = dao.all().map(::toRecord)

    fun forFicha(fuente: String, slug: String): List<DecisionRecord> = dao.forFicha(fuente, slug).map(::toRecord)

    /** Guarda [records]: si ya había una decisión con la misma clave, queda la que dice [merge]. */
    fun put(records: Collection<DecisionRecord>) = inTransaction {
        records.forEach { r ->
            val old = dao.get(r.fuente, r.slug, r.anilistId, r.veredicto.name)?.let(::toRecord)
            val next = merge(old, r)
            if (next != old) dao.put(toRow(next))
        }
    }

    /** Marca estas fichas ([fuente], [slug]) como «por decidir»: ningún trabajo automático las aplica hasta que el usuario decida. Solo local. */
    fun setNeedsDecision(fichas: Collection<Pair<String, String>>) = inTransaction {
        fichas.forEach { (fuente, slug) -> dao.put(DecisionRow(fuente, slug, 0, REVISAR, 0, false, 0)) }
    }

    fun needsDecision(fuente: String, slug: String): Boolean = dao.needsDecision(fuente, slug)

    /** Quita la marca «por decidir» de estas fichas ([fuente], [slug]); no toca ninguna decisión del usuario. Devuelve cuántas tenían marca. */
    fun clearNeedsDecision(fichas: Collection<Pair<String, String>>): Int = run {
        var cleared = 0
        inTransaction { fichas.forEach { (fuente, slug) -> if (dao.needsDecision(fuente, slug)) { dao.clearNeedsDecision(fuente, slug); cleared++ } } }
        cleared
    }

    private fun toRecord(row: DecisionRow) = DecisionRecord(row.fuente, row.slug, row.anilistId, Veredicto.valueOf(row.veredicto), row.fecha, row.fiable, row.vista)

    private fun toRow(r: DecisionRecord) = DecisionRow(r.fuente, r.slug, r.anilistId, r.veredicto.name, r.fecha, r.fiable, r.vista)

    internal companion object {
        /** Veredicto de la fila local «ficha por decidir»; no es un [Veredicto]. */
        const val REVISAR = "REVISAR"

        /**
         * Lo que queda al guardar [incoming] sobre [old] (la misma clave): la fecha de decisión más reciente; con la misma fecha, se conserva la hora de vista y la
         * fiabilidad no se rebaja; con otra más antigua, no cambia nada. Una fecha 0 nunca es fiable.
         */
        fun merge(old: DecisionRecord?, incoming: DecisionRecord): DecisionRecord {
            val next = when {
                old == null || incoming.fecha > old.fecha -> incoming
                incoming.fecha == old.fecha -> old.copy(fiable = old.fiable || incoming.fiable)
                else -> old
            }
            return if (next.fecha == 0L && next.fiable) next.copy(fiable = false) else next
        }
    }
}
