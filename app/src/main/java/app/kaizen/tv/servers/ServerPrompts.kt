package app.kaizen.tv.servers

import androidx.activity.ComponentActivity
import app.kaizen.R
import app.kaizen.commons.appString
import app.kaizen.tv.streaming.ChoiceOption
import app.kaizen.tv.streaming.ChoicePrompt
import app.kaizen.tv.streaming.LoadProgress
import app.kaizen.videoservers.Server
import app.kaizen.videoservers.VideoServer

/** Las preguntas al usuario (idioma, servidor y calidad): la ventana de fases se oculta mientras tanto. */
internal class ServerPrompts(private val activity: ComponentActivity, private val progress: LoadProgress) {
    private fun ask(title: String, subtitle: String, options: List<ChoiceOption>, onResult: (Int?) -> Unit) {
        progress.setVisible(false)
        ChoicePrompt.show(activity, title, subtitle, options) { position ->
            progress.setVisible(true)
            onResult(position)
        }
    }

    /** 0 = subtitulado, 1 = doblado, null = Atrás. */
    fun language(onResult: (Int?) -> Unit) =
        ask("Selecciona idioma", "", listOf(ChoiceOption(0, "Subtitulado"), ChoiceOption(1, "Doblado")), onResult)

    /**
     * Agrupados por la fuente que los ofrece. Los que venían fallando o están en pausa ([aside]) salen al final de su grupo con el icono de aviso, pero se pueden
     * elegir: un enlace roto no condena a los demás enlaces del mismo servidor. El id es la posición en esta lista (primero los buenos, luego los apartados).
     * [onResult] recibe la posición (null = Atrás) y el servidor elegido.
     */
    fun server(
        shown: List<Server>,
        aside: List<Server>,
        label: (Server) -> String,
        group: (Server) -> String?,
        note: (Server) -> String?,
        onResult: (position: Int?, chosen: Server?) -> Unit
    ) {
        val enabled = shown.mapIndexed { index, server -> ChoiceOption(index, label(server), group = group(server)) }
        val warned = aside.mapIndexed { index, server ->
            ChoiceOption(shown.size + index, label(server), note = note(server), group = group(server), warning = true)
        }
        ask("Selecciona servidor", if (shown.isEmpty()) appString(R.string.ui_ningun_servidor_funciona_ahora_mismo) else "", enabled + warned) { position ->
            onResult(position, position?.let { (shown + aside).getOrNull(it) })
        }
    }

    fun quality(server: VideoServer, onResult: (Int?) -> Unit) =
        ask(server.name, "Selecciona calidad", server.options.mapIndexed { index, option -> ChoiceOption(index, option.name ?: "") }, onResult)
}
