package app.kaizen.tv

import app.kaizen.domain.Library
import app.kaizen.domain.SeriesStatuses
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import app.kaizen.commons.JsExtractor
import app.kaizen.commons.KaizenSettings
import app.kaizen.commons.doOnUIGlobal
import app.kaizen.commons.logError
import app.kaizen.commons.logUnlessCancelled
import app.kaizen.player.openWebPlayer
import app.kaizen.pojos.av1.Record
import app.kaizen.tv.streaming.LoadProgress
import app.kaizen.tv.streaming.LoadStep
import app.kaizen.tv.streaming.LoadSteps
import app.kaizen.tv.servers.PlayerLauncher
import app.kaizen.tv.servers.ServerAttempts
import app.kaizen.tv.servers.ServerChecker
import app.kaizen.tv.servers.ServerFetcher
import app.kaizen.tv.servers.ServerPrompts
import app.kaizen.tv.servers.ServerSelector
import app.kaizen.tv.servers.bestOption
import app.kaizen.tv.servers.UsedServer
import kotlinx.coroutines.Job
import app.kaizen.videoservers.Option
import app.kaizen.videoservers.Server
import app.kaizen.videoservers.VideoServer
import app.kaizen.videoservers.WebServer
import kotlinx.coroutines.launch
import app.kaizen.commons.background
import app.kaizen.tv.ui.KaizenToast
import app.kaizen.R
import app.kaizen.commons.appString
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration


class TVServersFactory private constructor(
    private val activity: ComponentActivity,
    private val url: String,
    private val name: String,
    private val chapter: String,
    private val record: Record,
    private val serversInterface: ServersInterface,
    private val choice: ServerChoice,
    /** Ranura de «una petición a la vez» de esta búsqueda: solo ella la libera. */
    private val slot: Any,
    /** Ventana con las fases; Atrás llama a [cancel]. */
    private val progress: LoadProgress
) {
    @Volatile private var cancelled = false
    /** Esta petición ya terminó (con éxito, fallo o cancelación): [onFinish][ServersInterface.onFinish] se avisa una sola vez. */
    private val ended = AtomicBoolean(false)
    @Volatile private var job: Job? = null

    private var servers: MutableList<Server> = ArrayList()
    private var subServes: List<Server> = emptyList()
    private var dubServers: List<Server> = emptyList()

    private var current: VideoServer? = null
    // El servidor recordado se intenta una sola vez; si falla, sale la lista.
    @Volatile private var rememberedTried = false
    /** El servidor que se intentó (recordado o elegido) falló: la lista sale de inmediato, sin volver a comprobar todos. */
    @Volatile private var attemptFailed = false
    private var used: UsedServer? = null

    private val fetcher = ServerFetcher(activity, record) { cancelled }
    private val attempts = ServerAttempts(fetcher::sourceOf)
    private val checker = ServerChecker(attempts)
    private val prompts = ServerPrompts(activity, progress)
    private val selector = ServerSelector(name, fetcher::sourceOf)
    private val launcher = PlayerLauncher(activity, name, chapter, record)
    /** Ya se están consultando las fuentes pendientes: una segunda llamada no lanza otra consulta en paralelo. */
    private val loadingRemaining = AtomicBoolean(false)

    /** El intento con el servidor recordado falló y quedaban fuentes sin consultar: se consultan ahora y sale la lista completa. */
    private fun loadRemainingSources() {
        if (!loadingRemaining.compareAndSet(false, true)) return
        activity.lifecycleScope.launch {
            progress.begin(LoadStep.SERVERS, "Buscando en otras fuentes")
            try {
                fetcher.fetchPending(null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (cancelled) return@launch
                logUnlessCancelled(e)
            }
            if (cancelled) return@launch
            progress.done(LoadStep.SERVERS, fetcher.summary())
            servers = fetcher.applyFound()
            showServerList()
        }
    }

    /** Servidores del capítulo en las fuentes que no son animeav1. */
    private suspend fun loadSourceServers(source: app.kaizen.source.AnimeSource) {
        progress.begin(LoadStep.SERVERS, source.name)
        try {
            // Con el servidor recordado en uso no se espera a todas las fuentes: se para en cuanto una lo ofrece (el resto se carga solo si falla).
            fetcher.fetchFrom(source, if (choice.useRemembered()) selector.wanted() else null)
            if (cancelled) return
            if (fetcher.isEmpty) {
                progress.fail(LoadStep.SERVERS, "Ninguno se puede reproducir aquí")
                KaizenToast.toast("Ningún servidor de ${source.name} se puede reproducir aquí")
                finish(false, false)
                return
            }
            progress.done(LoadStep.SERVERS, fetcher.summary())
            servers = fetcher.applyFound()
            showServerList()
        } catch (e: Exception) {
            if (cancelled) return
            logUnlessCancelled(e)
            progress.fail(LoadStep.SERVERS, "No respondió")
            KaizenToast.toast("No se pudieron cargar los servidores de ${source.name}")
            finish(false, false)
        }
    }

    /** Fin de la petición: se libera para la siguiente y se avisa a la pantalla. */
    private fun finish(started: Boolean, success: Boolean) {
        if (!ended.compareAndSet(false, true)) return
        release(slot)
        // Un fallo deja ver unos instantes qué fase falló antes de cerrar la ventana.
        progress.close(if (success) Duration.ZERO else FAILURE_VISIBLE)
        serversInterface.onFinish(started, success)
    }

    /** El usuario pulsó Atrás en la ventana de fases: se corta todo y se libera la ranura para poder pedir otro capítulo. */
    fun cancel() {
        // Antes del CAS: así ninguna ruta de fondo que ya pasó su comprobación de [cancelled] gana la carrera con [finish].
        cancelled = true
        if (!ended.compareAndSet(false, true)) return
        job?.cancel()
        release(slot)
        progress.close()
        serversInterface.onFinish(false, false)
    }

    fun showServerList() {
        // Falló el recordado y no se habían consultado todas las fuentes: primero se completan.
        // También al volver a la lista tras usar el recordado (Atrás en calidades, Mega, navegador): la lista debe llevar todas las fuentes.
        if (fetcher.hasPending && (attemptFailed || rememberedTried)) return loadRemainingSources()
        servers.forEach(attempts::track)
        checker.setAsideUnusable(servers)
        if (servers.isEmpty()) return renderServerList()
        // «Elegir servidor» enseña la lista de inmediato: el usuario decide y no espera a que se prueben uno a uno. Igual cuando ya se intentó
        // el servidor recordado y falló: comprobar el resto antes de enseñar la lista dejaba al usuario en «Comprobando servidores» sin ver nada.
        if (choice == ServerChoice.ASK || attemptFailed) return renderServerList()
        when (checker.state(servers)) {
            true -> return renderServerList()
            false -> return
            null -> checker.started(servers)
        }
        // La comprobación trabaja sobre esta lista; si mientras tanto se cambia de lista (SUB/DUB), su resultado se descarta.
        val list = servers
        progress.begin(LoadStep.SERVER, "Comprobando servidores")
        // Si la comprobación revienta, la fase no puede quedarse en «Comprobando»: se marca fallida y se cierra la ventana.
        background(onError = { e ->
            logError(e)
            if (!cancelled) {
                progress.fail(LoadStep.SERVER, "Error al comprobar los servidores")
                KaizenToast.toast(appString(R.string.ui_error_en_servidor))
                finish(false, false)
            }
        }) {
            selector.sort(list)
            if (list.size > 1 || list.first() !is WebServer) KaizenToast.toast(appString(R.string.ui_comprobando_servidores))
            // Qué servidor se está probando ahora, para ver por qué tarda.
            val anyLeft = checker.check(list) { server, tried, total ->
                progress.begin(LoadStep.SERVER, "Conectando con ${fetcher.label(server)} ($tried/$total)")
            }
            if (servers !== list || cancelled) return@background
            // Aunque no quede ninguno, se enseña la lista (todos deshabilitados): cerrar con un aviso no dice cuáles ni hasta cuándo.
            if (!anyLeft) progress.fail(LoadStep.SERVER, "Ninguno funciona ahora mismo")
            renderServerList()
        }
    }

    private fun renderServerList() {
        doOnUIGlobal {
            try {
                renderOrAdvance()
            } catch (e: Exception) {
                // Antes solo se anotaba: la fase se quedaba en «Comprobando» y la ventana de carga sin cerrar.
                logUnlessCancelled(e)
                progress.fail(LoadStep.SERVER, "Error al mostrar los servidores")
                KaizenToast.toast(appString(R.string.ui_error_en_servidor))
                finish(false, false)
            }
        }

    }

    /** Qué sigue con la lista de servidores: nada si se canceló, cerrar si no hay ninguno, usar el recordado, pedir las demás fuentes o preguntar. */
    private fun renderOrAdvance() {
        if (cancelled) return
        if (servers.isEmpty() && checker.disabled.isEmpty()) return noServersLeft()
        selector.sort(servers)
        // Kaizen: se usa directamente el servidor recordado (un solo intento; si falla sale la lista), según cómo se pidió (ServerChoice).
        val preferred = if (!rememberedTried && choice.useRemembered()) selector.pick(servers) else null
        rememberedTried = true
        if (preferred != null) return analyzeRemembered(preferred)
        // Sin recordado utilizable (en pausa, roto o de otra fuente aún sin consultar): la lista lleva todas las fuentes.
        if (fetcher.hasPending) return loadRemainingSources()
        askServer()
    }

    private fun noServersLeft() {
        progress.fail(LoadStep.SERVER, "Sin servidores")
        KaizenToast.toast(appString(R.string.ui_sin_servidores_disponibles))
        finish(false, false)
    }

    private fun analyzeRemembered(server: Server) {
        KaizenToast.toast("Servidor: ${server.name}")
        analyzeServer(server)
    }

    private fun askServer() {
        prompts.server(servers.toList(), checker.disabled, fetcher::listLabel, fetcher::group, checker::pauseNote) { position, chosen ->
            when {
                position == null -> cancel()
                chosen != null -> analyzeServer(chosen)
                else -> showServerList()
            }
        }
    }

    fun analyzeMulti(position: Int) {
        when (position) {
            0 -> this.servers = subServes.toMutableList()
            1 -> this.servers = dubServers.toMutableList()
        }
        checker.newList()
        showServerList()
    }

    /** [server] es el único candidato que queda en la petición (no hay otro al que volver). */
    private fun isOnlyCandidate(server: Server) = servers.none { it !== server } && checker.disabled.none { it !== server }

    fun analyzeServer(chosen: Server) {
        background {
            try {
                openServer(chosen)
            } catch (e: Exception) {
                // Kaizen: antes la excepción se tragaba y no volvía a salir la lista de servidores.
                logUnlessCancelled(e)
                progress.fail(LoadStep.SERVER, "Error en el servidor")
                failAttempt(R.string.ui_error_en_servidor)
            }
        }
    }

    private suspend fun openServer(chosen: Server) {
        if (cancelled) return
        val text = chosen.name
        progress.begin(LoadStep.SERVER, text)
        attempts.track(chosen)
        attempts.newAttempt(chosen)
        val server = chosen.verified()
        if (cancelled) return
        // Si lo apartado ahora abre, deja de estar apartado.
        if (server != null && server.options.isNotEmpty()) checker.clearBroken(chosen, servers)
        when {
            // Con un solo servidor y ninguno apartado no hay lista que enseñar; si no, vuelve la lista con este con el aviso.
            server == null && isOnlyCandidate(chosen) -> {
                progress.fail(LoadStep.SERVER, "$text no responde")
                KaizenToast.toast(appString(R.string.ui_error_en_servidor_intente_mas_tarde))
                finish(false, false)
            }
            server == null -> {
                progress.fail(LoadStep.SERVER, "$text no responde")
                checker.setBroken(chosen)
                failAttempt(R.string.ui_error_en_servidor)
            }
            server.options.isEmpty() -> {
                progress.fail(LoadStep.SERVER, "$text sin vídeo")
                checker.setBroken(chosen)
                failAttempt(R.string.ui_error_en_servidor)
            }
            server.haveOptions() -> {
                useServer(text, chosen)
                progress.done(LoadStep.SERVER, text)
                showOptions(server)
            }
            chosen is WebServer -> openInBrowser(chosen, server, text)
            text.lowercase(Locale.getDefault()).contains("mega") -> {
                KaizenToast.toast(appString(R.string.ui_no_se_puede_usar_mega_en_tv))
                showServerList()
            }
            else -> {
                useServer(text, chosen)
                progress.done(LoadStep.SERVER, text)
                startStreaming(server.option)
            }
        }
    }

    /** El intento falló: se anota, se avisa y vuelve la lista de servidores. */
    private fun failAttempt(message: Int) {
        attemptFailed = true
        KaizenToast.toast(appString(message))
        showServerList()
    }

    private fun openInBrowser(chosen: Server, server: VideoServer, text: String) {
        try {
            if (cancelled) return
            progress.done(LoadStep.SERVER, text)
            openWebPlayer(activity, checkNotNull(server.option.url) { "Servidor web sin URL" }, name)
            progress.done(LoadStep.CHAPTER, "Abriendo el navegador")
            background(onError = { logError(it); KaizenToast.toast("No se pudo marcar el capítulo como visto") }) {
                Library.addChapter(record)
                SeriesStatuses.autoWatching(record.name, record.source, record.slug, record.aid)
            }
            finish(false, true)
        } catch (_: Exception) {
            KaizenToast.toast(appString(R.string.ui_error_al_abrir_explorador_web))
            showServerList()
        }
    }

    fun analyzeOption(position: Int) {
        current?.let { startStreaming(it.options[position]) }
    }

    /** Recuerda el servidor elegido para este anime y como último usado. */
    private fun useServer(text: String, chosen: Server) {
        ServerMemory.remember(name, text)
        used = UsedServer(text, chosen.name, fetcher.sourceOf(chosen))
    }

    private fun showOptions(server: VideoServer) {
        this.current = server
        // En automático se toma la calidad más alta sin preguntar.
        if (choice.useRemembered()) bestOption(server.options.map { it.name })?.let { return analyzeOption(it) }
        prompts.quality(server) { position ->
            // Atrás en las calidades vuelve a la lista de servidores.
            if (position == null) showServerList() else analyzeOption(position)
        }
    }

    private fun startStreaming(option: Option) {
        progress.begin(LoadStep.CHAPTER, "Preparando el reproductor")
        // Kaizen: se prepara en segundo plano (arrancar el proxy abre un socket) y solo el
        // startActivity va al hilo principal.
        background(onError = { logError(it); KaizenToast.toast("No se pudo marcar el capítulo como visto") }) {
            // Cancelado antes de empezar: no se marca como visto un capítulo que no se va a reproducir.
            if (cancelled) return@background
            Library.addChapter(record)
            SeriesStatuses.autoWatching(record.name, record.source, record.slug, record.aid)
            val intent = try {
                launcher.intent(option, used)
            } catch (e: IOException) {
                logError(e)
                KaizenToast.toastLong(appString(R.string.ui_no_se_pudo_preparar_el_video_para_el_reproductor))
                null
            } catch (e: IllegalStateException) {
                KaizenToast.toastLong(appString(R.string.ui_instala_un_reproductor_externo_o_cambia_a_reprod))
                null
            }
            doOnUIGlobal {
                if (cancelled) return@doOnUIGlobal
                if (intent != null) progress.done(LoadStep.CHAPTER, "Listo") else progress.fail(LoadStep.CHAPTER, "No se pudo preparar el vídeo")
                intent?.let { activity.startActivity(it) }
                finish(false, intent != null)
            }
        }
    }

    fun get() {
        job = activity.lifecycleScope.launch {
            // Kaizen: capítulos de otras fuentes traen sus servidores de su propia página.
            val source = app.kaizen.source.AnimeSources.of(record.source)
            fetcher.defaultSourceName = source.name
            if (source.id != app.kaizen.source.AnimeAv1.ID) {
                progress.skip(LoadStep.CLOUDFLARE, "No aplica en ${source.name}")
                loadSourceServers(source)
                return@launch
            }
            LoadSteps.cloudflare(app.kaizen.bypass.BypassStatus.snapshot.value, System.currentTimeMillis())
                .let { (state, detail) -> progress.set(LoadStep.CLOUDFLARE, state, detail) }
            progress.begin(LoadStep.SERVERS, "animeav1")
            try {
                val response = JsExtractor.processLinkMultiple(url, listOf("embeds", "downloads"))
                val lists = response.mapNotNull { (_, jSONArray) -> jSONArray?.getJSONObject(0) }
                // getJSONArray y no optJSONArray: una respuesta con otra forma es un error, no una lista vacía.
                subServes = fetcher.fromEntries(lists.filter { it.has("SUB") }.map { it.getJSONArray("SUB") })
                dubServers = fetcher.fromEntries(lists.filter { it.has("DUB") }.map { it.getJSONArray("DUB") })
                if (cancelled) return@launch
                progress.done(LoadStep.SERVERS, if (dubServers.isNotEmpty()) "SUB ${subServes.size} · DUB ${dubServers.size}" else "${subServes.size} servidores")
                if (dubServers.isNotEmpty()) {
                    prompts.language { position ->
                        if (position == null) cancel() else analyzeMulti(position)
                    }
                } else {
                    // Los mismos que en la elección SUB/DUB: ordenados y solo los que se pueden reproducir.
                    this@TVServersFactory.servers = subServes.toMutableList()
                    showServerList()
                }
            } catch (e: Exception) {
                if (cancelled) return@launch
                logUnlessCancelled(e)
                this@TVServersFactory.servers = ArrayList()
                progress.fail(LoadStep.SERVERS, if (e is app.kaizen.commons.HostGate.HostDownException) "Fuente en pausa" else "No respondió")
                KaizenToast.toast(appString(R.string.ui_no_se_pudieron_cargar_los_servidores))
                finish(false, false)
            }
        }

    }

    /** Cómo elegir servidor al reproducir. */
    enum class ServerChoice {
        /** Siempre la lista («Elegir servidor» del menú de la tarjeta). */
        ASK,
        /** El recordado sin preguntar («Seguir viendo», capítulo siguiente o anterior). */
        REMEMBERED,
        /** Según el ajuste «Usar último servidor». */
        SETTING;

        fun useRemembered() = this == REMEMBERED || (this == SETTING && KaizenSettings.autoServer)
    }

    interface ServersInterface {
        fun onFinish(started: Boolean, success: Boolean)
    }

    companion object {
        /**
         * Solo una petición a la vez (como en UKIKU): una segunda pulsación mientras se buscan servidores no lanza
         * otra búsqueda contra los mismos servidores externos. Si una petición queda colgada (la pantalla se cerró
         * sin terminar), deja de bloquear pasado [BUSY_TIMEOUT].
         */
        private val BUSY_TIMEOUT = 60.seconds

        /** Cuánto se deja ver la ventana de fases tras un fallo. */
        private val FAILURE_VISIBLE = 1500.milliseconds

        private class Busy(val slot: Any, val since: Long)

        private val busy = AtomicReference<Busy?>(null)

        /** Ranura nueva si no hay otra búsqueda en curso (o la anterior quedó colgada); null si la hay. */
        private fun acquire(): Any? {
            val now = System.currentTimeMillis()
            val current = busy.get()
            if (current != null && now - current.since <= BUSY_TIMEOUT.inWholeMilliseconds) return null
            val slot = Any()
            return slot.takeIf { busy.compareAndSet(current, Busy(it, now)) }
        }

        private fun release(slot: Any) {
            busy.get()?.takeIf { it.slot === slot }?.let { busy.compareAndSet(it, null) }
        }

        /** Capítulo de un registro; la actividad recibe el resultado si es [ServersInterface]. */
        fun start(activity: ComponentActivity, record: Record, choice: ServerChoice = ServerChoice.SETTING) {
            start(activity, record.chapterUrl(), record.name, record.chapter(), record,
                activity as? ServersInterface, choice)
        }

        fun start(
            activity: ComponentActivity,
            url: String,
            name: String,
            chapter: String,
            record: Record,
            serversInterface: ServersInterface?,
            choice: ServerChoice = ServerChoice.SETTING
        ) {
            serversInterface ?: return
            val slot = acquire() ?: return KaizenToast.toast(appString(R.string.ui_solo_una_peticion_a_la_vez))
            // Atrás puede llegar antes de que exista la petición (el trabajo aún no ha arrancado): se recuerda y se cancela al crearla.
            val pendingCancel = AtomicBoolean(false)
            val created = AtomicReference<TVServersFactory?>(null)
            val progress = LoadProgress.show(activity, "Cargando capítulo", "$name · $chapter") {
                pendingCancel.set(true)
                created.get()?.cancel() ?: release(slot)
            }
            background {
                val factory = TVServersFactory(activity, url, name, chapter, record, serversInterface, choice, slot, progress)
                created.set(factory)
                if (pendingCancel.get()) factory.cancel() else factory.get()
            }
        }
    }
}
