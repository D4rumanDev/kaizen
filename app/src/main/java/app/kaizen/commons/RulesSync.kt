package app.kaizen.commons

import app.kaizen.source.RuleStore

/**
 * Qué hace una copia de sincronización con las reglas del usuario. De la versión 3 entran las decisiones sobre fichas, fundidas por marca de
 * tiempo ([RuleStore]); de una versión anterior no entra nada (ni sus reglas por id de serie ni sus grupos: eran el origen de las uniones que
 * volvían). Un fichero que no cumpla el contrato se rechaza entero y sin efecto.
 */
object RulesSync {
    /** [applied]: se fundieron decisiones; [ignoredOlder]: reglas y grupos de una versión anterior que no se usaron; [rejected]: el fichero no cumplía el contrato. */
    class Outcome(val applied: Boolean, val ignoredOlder: Int, val rejected: Boolean) {
        /** La línea para el registro, o null si no hay nada que contar. */
        fun message(version: Int): String? = when {
            rejected -> "reglas ajenas de versión $version rechazadas: el fichero no cumple el formato"
            ignoredOlder > 0 -> "reglas ajenas de versión $version ignoradas: $ignoredOlder"
            else -> null
        }
    }

    fun apply(data: KaizenBackup.Data, store: RuleStore): Outcome {
        if (data.version < KaizenBackup.RULES_FORMAT) {
            val ignored = data.groups.count { it.size > 1 } + if (data.titles.isNotEmpty()) 1 else 0
            return Outcome(applied = false, ignoredOlder = ignored, rejected = false)
        }
        if (data.rules.isBlank()) return Outcome(applied = false, ignoredOlder = 0, rejected = false)
        val remote = store.parseRemote(data.rules) ?: return Outcome(applied = false, ignoredOlder = 0, rejected = true)
        return Outcome(applied = store.update { it.merge(remote) }, ignoredOlder = 0, rejected = false)
    }
}
