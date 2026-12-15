package app.kaizen.source

/**
 * Los «no» antiguos de las dudas de AniList: filas de usuario «sin resultado» y sin anime. No guardan qué anime se rechazó, así que no pueden viajar ni
 * evitar que el emparejado proponga otro: se eliminan (con copia verificada y orden expresa) y cada ficha queda «por decidir» (ningún trabajo automático la
 * aplica hasta que se decida). Los «sí» y los enlaces automáticos no se tocan. Los «no» nuevos no son de esta forma: llevan el anime en el registro.
 */
internal object OldRejections {
    /** Cuántos «no» antiguos hay; no escribe nada. */
    fun preview(links: AnimeFuenteDao): Int = rows(links).size

    /**
     * Elimina los «no» antiguos y marca sus fichas «por decidir», todo en una transacción; devuelve cuántos. Sin [backupConfirmed] lanza y no hace nada.
     * [remove] quita el «no» antiguo de una ficha (y solo ese tipo de fila). Repetirla no cambia nada.
     */
    fun clean(links: AnimeFuenteDao, decisions: DecisionStore, remove: (String, String) -> Unit, inTransaction: (() -> Unit) -> Unit, backupConfirmed: Boolean): Int {
        require(backupConfirmed) { "Falta confirmar la copia verificada: no se eliminan los «no» antiguos" }
        var removed = 0
        inTransaction {
            val old = rows(links)
            old.forEach { remove(it.fuente, it.slug) }
            decisions.setNeedsDecision(old.map { it.fuente to it.slug })
            removed = old.size
        }
        return removed
    }

    private fun rows(links: AnimeFuenteDao) = links.all().filter { it.origen == AnimeFuente.USUARIO && it.estado == AnimeFuente.SIN_RESULTADO && it.anilistId == null }
}
