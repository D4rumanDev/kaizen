package app.kaizen.domain

import androidx.media3.common.PlaybackException

/**
 * La causa de una excepción de conexión: nombre sin resolver, tiempo agotado, conexión rechazada o cortada, TLS, o el código HTTP
 * (403 bloqueo, 404 no existe, 4xx rechazo, 5xx error del servidor). null si no hay excepción.
 */
fun ConnectionStats.causeOf(e: Throwable?): Cause? = when (e) {
    null -> null
    is java.net.UnknownHostException -> Cause.DNS
    is java.net.SocketTimeoutException, is kotlinx.coroutines.TimeoutCancellationException -> Cause.TIMEOUT
    // Una cancelación (extiende IllegalStateException) no es un fallo de la página: que no caiga en «Página no entendida».
    is kotlinx.coroutines.CancellationException -> Cause.OTHER
    is javax.net.ssl.SSLException -> Cause.TLS
    is org.jsoup.HttpStatusException -> causeOfHttp(e.statusCode)
    is java.net.ConnectException, is java.net.NoRouteToHostException, is java.net.SocketException, is java.io.EOFException -> Cause.CONNECTION
    // El extractor esperaba otra página (JSON y llega HTML, un patrón que no aparece…): ha cambiado o la web devuelve una verificación.
    is org.json.JSONException, is IllegalStateException, is NullPointerException, is IndexOutOfBoundsException, is NumberFormatException -> Cause.EXTRACTOR
    else -> Cause.OTHER
}

/** La causa de un código HTTP de error: 403 bloqueo, 404 no existe, 4xx rechazo, 5xx error del servidor. */
fun ConnectionStats.causeOfHttp(status: Int): Cause = when (status) {
    403 -> Cause.BLOCKED
    404, 410 -> Cause.NOT_FOUND
    in 400..499 -> Cause.REJECTED
    in 500..599 -> Cause.SERVER_ERROR
    else -> Cause.OTHER
}

/**
 * La causa de un fallo del **reproductor**: primero la cadena de causas de la excepción (el mismo [causeOf] de las conexiones y el código HTTP, si lo hay)
 * y, si no dice nada, el [errorCode] de ExoPlayer.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun ConnectionStats.causeOfPlayback(errorCode: Int, e: Throwable?): Cause {
    val chain = generateSequence(e) { it.cause }.take(8).toList()
    chain.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.let { return causeOfHttp(it.responseCode) }
    chain.firstNotNullOfOrNull { causeOf(it).takeIf { cause -> cause != Cause.OTHER && cause != Cause.EXTRACTOR } }?.let { return it }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> Cause.TIMEOUT
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> Cause.CONNECTION
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> Cause.NOT_FOUND
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> Cause.NO_VIDEO
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> Cause.BAD_FILE
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> Cause.DECODER
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> Cause.AUDIO_OUTPUT
        else -> Cause.OTHER
    }
}
