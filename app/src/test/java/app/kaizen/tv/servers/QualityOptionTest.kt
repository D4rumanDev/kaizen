package app.kaizen.tv.servers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityOptionTest {
    @Test fun eligeLaDeMasLineas() = assertEquals(1, bestOption(listOf("360p", "1080p", "720p")))

    @Test fun sinNumeroSePregunta() {
        assertNull(bestOption(listOf("HD", null)))
        assertNull(bestOption(emptyList()))
    }

    @Test fun elNumeroPuedeIrDentroDelNombre() = assertEquals(1, bestOption(listOf("Default", "HLS 720P (SUB)")))
}
