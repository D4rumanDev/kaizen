package app.kaizen.commons.warp

import android.content.Context
import app.kaizen.App
import app.kaizen.commons.DebugLog
import app.kaizen.commons.HostGate
import app.kaizen.commons.SecretStore
import app.kaizen.commons.KaizenSettings
import app.kaizen.commons.LaLigaBlock
import app.kaizen.commons.logError
import app.kaizen.source.AnimeSources
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.InetEndpoint
import com.wireguard.config.InetNetwork
import com.wireguard.config.Interface
import com.wireguard.config.Peer
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import app.kaizen.commons.connectTimeout
import app.kaizen.commons.readTimeout

/**
 * El túnel WARP (WireGuard de Cloudflare) **solo para el tráfico de Kaizen**: es una VPN de Android limitada a esta app
 * (`includeApplication`), así que el resto de la TV no se toca. Lo usa para llegar a las fuentes cuando un operador bloquea por IP las
 * direcciones de Cloudflare durante un partido de LaLiga (ver [LaLigaBlock]). Sin ajustes técnicos: la cuenta gratuita se registra sola la primera vez.
 *
 * Android exige que el usuario acepte una vez el aviso de VPN ([VpnConsentActivity]); no se puede saltar. El motor es el de la librería
 * oficial `com.wireguard.android:tunnel` (trae su código nativo; no hace falta instalar Go). El registro usa la API de cliente de Cloudflare, que no
 * es pública ni está documentada: puede dejar de funcionar y sus condiciones de uso pueden no permitirlo. Por eso va apagado de fábrica.
 */
object WarpTunnel {
    private const val FILE = "kaizen_warp"
    private const val API = "https://api.cloudflareclient.com/v0a1922/reg"
    private const val PEER_FALLBACK_NAME = "kaizen"
    private const val KEY_SEALED = "private_sealed"
    private const val KEY_LEGACY = "private"

    private val backend by lazy { GoBackend(App.context) }
    private val tunnel = object : Tunnel {
        override fun getName() = PEER_FALLBACK_NAME
        override fun onStateChange(newState: Tunnel.State) { DebugLog.info("WARP", "Túnel: $newState") }
    }

    @Volatile private var clearSince = 0L

    /** Un cliente HTTP con la validación TLS estricta del sistema siempre, aunque el usuario ponga «permisiva» en las fuentes: aquí se reciben las claves del túnel. */
    private val strictClient by lazy { okhttp3.OkHttpClient.Builder().connectTimeout(10.seconds).readTimeout(15.seconds).build() }

    /** Una sola evaluación a la vez: subir o bajar el túnel y registrar la cuenta no se hacen en paralelo. */
    private val lock = kotlinx.coroutines.sync.Mutex()
    private var watcher: kotlinx.coroutines.Job? = null

    /** Revisa el modo al abrir la app y cada [CHECK]; llamarla otra vez no abre otro bucle. */
    @Synchronized fun watch() {
        if (watcher?.isActive == true) return
        watcher = app.kaizen.commons.AppScope.launch {
            while (true) {
                if (WarpMode.of(KaizenSettings.warpMode) != WarpMode.OFF || isUp()) {
                    app.kaizen.commons.runCatchingCoop { evaluate() }.onFailure { logError(it) }
                }
                kotlinx.coroutines.delay(CHECK)
            }
        }
    }

    private val CHECK = 5.minutes

    private fun prefs() = app.kaizen.commons.KaizenStore.prefs(FILE)

    /**
     * El túnel está subido. Sin cuenta guardada nunca se ha subido, así que ni se toca el motor nativo (con el modo apagado, que es lo normal,
     * la librería ni se carga).
     */
    fun isUp(): Boolean = hasAccount() && runCatching { backend.getState(tunnel) == Tunnel.State.UP }.getOrDefault(false)

    /** El usuario ya aceptó el aviso de VPN de Android para esta app. */
    fun hasConsent(context: Context): Boolean = android.net.VpnService.prepare(context) == null

    /** Hay una cuenta guardada (con la clave cifrada, o en claro si es de una versión anterior y aún no se ha migrado). */
    private fun hasAccount(): Boolean = prefs().let { it.contains(KEY_SEALED) || it.contains(KEY_LEGACY) }

    /**
     * La cuenta guardada. La clave privada va cifrada con el Keystore del equipo ([SecretStore]); una cuenta de una versión anterior, con la clave en claro, se
     * cifra aquí la primera vez que se lee. Si el Keystore falla no se descifra ni se cifra nada: la cuenta no sirve (se registra otra) y nunca se escribe en claro.
     */
    private fun savedAccount(): WarpAccount? = prefs().let { p ->
        val key = p.getString(KEY_SEALED, null)?.let(SecretStore::decrypt) ?: migrateLegacyKey(p) ?: return null
        WarpAccount(
            key, p.getString("public", null) ?: return null, p.getString("peer", null) ?: return null,
            p.getString("endpoint", null) ?: return null, p.getString("v4", null) ?: return null, p.getString("v6", null)
        )
    }

    private fun migrateLegacyKey(p: android.content.SharedPreferences): String? {
        val legacy = p.getString(KEY_LEGACY, null) ?: return null
        val sealed = SecretStore.encrypt(legacy) ?: return legacy.also { DebugLog.info("WARP", "No se pudo cifrar la clave de WARP: sigue en claro hasta que el Keystore funcione") }
        p.edit().putString(KEY_SEALED, sealed).remove(KEY_LEGACY).apply()
        DebugLog.info("WARP", "La clave de WARP se ha cifrado con el Keystore")
        return legacy
    }

    /** Guarda la cuenta con la clave cifrada; false (y no guarda nada) si el Keystore no puede cifrarla. */
    private fun save(account: WarpAccount): Boolean {
        val sealed = SecretStore.encrypt(account.privateKey) ?: return false
        prefs().edit().putString(KEY_SEALED, sealed).remove(KEY_LEGACY).putString("public", account.publicKey).putString("peer", account.peerPublicKey)
            .putString("endpoint", account.endpoint).putString("v4", account.addressV4).putString("v6", account.addressV6).apply()
        return true
    }

    /**
     * Olvida la cuenta de WARP (baja el túnel si estaba subido): la próxima vez que haga falta se registra otra con una clave nueva. Para que la clave no
     * sea permanente o si se sospecha de ella.
     */
    suspend fun renewAccount() = lock.withLock {
        if (isUp()) stop()
        prefs().edit().remove(KEY_SEALED).remove(KEY_LEGACY).remove("public").remove("peer").remove("endpoint").remove("v4").remove("v6").apply()
        DebugLog.info("WARP", "Cuenta olvidada: se registrará otra al subir el túnel")
    }

    /** La cuenta guardada o, la primera vez, una nueva registrada en Cloudflare (clave generada aquí; la privada no sale del dispositivo). */
    private suspend fun account(): WarpAccount? = savedAccount() ?: withContext(Dispatchers.IO) {
        // Si el Keystore no pudo guardar la clave de una cuenta recién registrada, no se registra otra a cada intento (cada una es una cuenta tirada en Cloudflare).
        if (keystoreBackoff()) return@withContext null
        val pair = KeyPair()
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val request = Request.Builder().url(API)
            .header("User-Agent", "okhttp/3.12.1").header("CF-Client-Version", "a-6.3-1922")
            .post(WarpAccount.registrationBody(pair.publicKey.toBase64(), iso).toRequestBody("application/json".toMediaType())).build()
        runCatching {
            strictClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null.also { DebugLog.info("WARP", "El registro respondió HTTP ${response.code}") }
                WarpAccount.parse(pair.privateKey.toBase64(), pair.publicKey.toBase64(), response.body?.string().orEmpty())
            }
        }.getOrNull()?.let { fresh ->
            if (save(fresh)) fresh else { keystoreFailedAt = System.currentTimeMillis(); DebugLog.info("WARP", "El Keystore no puede cifrar la clave: no se guarda la cuenta y se espera antes de registrar otra"); null }
        }
    }

    @Volatile private var keystoreFailedAt = 0L
    private val KEYSTORE_RETRY = 1.hours
    private fun keystoreBackoff() = keystoreFailedAt != 0L && System.currentTimeMillis() - keystoreFailedAt < KEYSTORE_RETRY.inWholeMilliseconds

    private fun config(account: WarpAccount): Config {
        val address = mutableListOf(InetNetwork.parse("${account.addressV4}/32"))
        account.addressV6?.let { address += InetNetwork.parse("$it/128") }
        // Sin servidor DNS propio: la app sigue usando el DNS de la red (AdGuard, el router), que además queda fuera del túnel al ser una dirección privada.
        val iface = Interface.Builder().addAddresses(address).setMtu(1280)
            .setKeyPair(KeyPair(Key.fromBase64(account.privateKey)))
            // Solo esta app: el resto del tráfico de la TV no entra en el túnel.
            .includeApplication(App.context.packageName).build()
        val peer = Peer.Builder().setPublicKey(Key.fromBase64(account.peerPublicKey))
            // Todo internet menos la red local (la NAS, el router): ver [WarpRoutes].
            .addAllowedIps(WarpRoutes.allowed().map(InetNetwork::parse))
            .setEndpoint(InetEndpoint.parse(account.endpoint)).setPersistentKeepalive(25).build()
        return Config.Builder().setInterface(iface).addPeer(peer).build()
    }

    /** Sube el túnel; devuelve por qué no si no se pudo. */
    suspend fun start(reason: String = "a mano"): String? {
        if (isUp()) return null
        if (!hasConsent(App.context)) return "Falta aceptar el aviso de VPN de Android: Configuración › Servidores y red › Túnel WARP"
        val account = account() ?: return if (keystoreBackoff()) "El Keystore del equipo no puede guardar la clave de WARP: no se subirá el túnel por ahora" else "No se pudo registrar la cuenta gratuita de WARP"
        return withContext(Dispatchers.IO) {
            try {
                backend.setState(tunnel, Tunnel.State.UP, config(account))
                DebugLog.info("WARP", "Túnel subido solo para Kaizen ($reason)")
                null
            } catch (e: Exception) {
                logError(e)
                "No se pudo subir el túnel: ${e.javaClass.simpleName}"
            }
        }
    }

    suspend fun stop(reason: String = "a mano") = withContext(Dispatchers.IO) {
        runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }.onFailure(::logError)
        DebugLog.info("WARP", "Túnel bajado ($reason)")
    }

    /**
     * Cambia el modo y lo aplica: guarda [mode], pide el aviso de VPN de Android si hace falta y sube o baja el túnel. Es el único camino para cambiar el modo
     * (Configuración y «Fuentes» lo usan); devuelve un aviso si había que subirlo y no se pudo.
     */
    suspend fun setMode(context: Context, mode: WarpMode): String? {
        KaizenSettings.warpMode = mode.label
        if (mode != WarpMode.OFF) app.kaizen.commons.warp.VpnConsentActivity.askIfNeeded(context)
        return evaluate()
    }

    /** Cómo está el túnel ahora: el modo elegido, el permiso de VPN, si hay cuenta de WARP registrada y si el túnel está subido. */
    data class Snapshot(val mode: WarpMode, val consent: Boolean, val account: Boolean, val up: Boolean)

    /** Lee el estado (toca el disco y el sistema: fuera del hilo principal). */
    fun snapshot(context: Context) = Snapshot(WarpMode.of(KaizenSettings.warpMode), hasConsent(context), hasAccount(), isUp())

    /** Estado para el menú y para ADB. */
    fun status(context: Context): String = snapshot(context).let { s ->
        "modo=${s.mode.label} | permiso_vpn=${if (s.consent) "concedido" else "falta"} | cuenta=${if (s.account) "registrada" else "sin registrar"} | tunel=${if (s.up) "subido" else "bajado"}"
    }

    /**
     * Mira el modo y, si hace falta, sube o baja el túnel. Se llama al abrir la app y cada pocos minutos mientras está abierta. Devuelve un aviso si
     * había que subirlo y no se pudo (falta el aviso de VPN, o el registro falló).
     */
    suspend fun evaluate(): String? = lock.withLock {
        val mode = WarpMode.of(KaizenSettings.warpMode)
        // Solo cuenta lo que el operador bloquea y el desvío de IP no ha rescatado: una fuente bloqueada que responde por otra IP no necesita el túnel.
        val listed = if (mode == WarpMode.ON_BLOCK) LaLigaBlock.blockedHosts(AnimeSources.selected.map { it.host }) else emptyList()
        val unrescued = listed.filter { HostGate.isDown(it) || HostGate.recentFailure(it) != null }
        // Con el túnel subido el propio túnel hace que los fallos desaparezcan: mientras la lista siga diciendo que están bloqueadas no se baja (si no, subiría y bajaría todo el partido).
        // También cuenta un fallo de vídeo o de carátulas por una IP de la lista ([LaLigaBlock.noteFailure]): las fuentes pueden responder por el desvío mientras lo demás no.
        val failingElsewhere = mode == WarpMode.ON_BLOCK && LaLigaBlock.failedRecently()
        val blocked = unrescued.isNotEmpty() || failingElsewhere || (listed.isNotEmpty() && isUp())
        val now = System.currentTimeMillis()
        if (blocked) clearSince = 0L else if (clearSince == 0L) clearSince = now
        when (WarpPolicy.decide(mode, blocked, isUp(), clearSince, now)) {
            WarpAction.START -> start(if (mode == WarpMode.ALWAYS) "modo siempre" else if (unrescued.isEmpty()) "fallos de vídeo o carátulas por IP bloqueada" else "bloqueadas sin respuesta: ${unrescued.joinToString()}")
            WarpAction.STOP -> { stop(if (mode == WarpMode.OFF) "modo apagado" else "sin bloqueo desde hace ${WarpPolicy.KEEP_AFTER_CLEAR.inWholeMinutes} min"); null }
            WarpAction.NONE -> null
        }
    }
}
