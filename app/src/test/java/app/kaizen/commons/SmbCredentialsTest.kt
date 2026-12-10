package app.kaizen.commons

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbCredentialsTest {
    @Test
    fun `las credenciales se borran solo al dejar el servidor`() {
        assertTrue(SmbFolder.leavesServer("smb://nas/copias", "smb://otro/copias"))
        assertTrue(SmbFolder.leavesServer("smb://nas/copias", null))
        assertFalse(SmbFolder.leavesServer("smb://nas/copias", "smb://NAS/otra"))
        assertFalse(SmbFolder.leavesServer(null, "smb://nas/copias"))
    }

    @Test
    fun `un fichero de ajustes no cambia la carpeta de red`() {
        assertTrue(SettingsBackup.NOT_RESTORED.containsAll(listOf("smb_url", "smb_usuario", "smb_auto")))
    }
}
