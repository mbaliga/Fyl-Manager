package io.github.mbaliga.fylz.network

import java.security.KeyFactory
import java.security.Provider
import java.security.Security
import javax.crypto.KeyAgreement
import net.schmizz.sshj.common.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android ships a cut-down provider under the name sshj needs; see [SshSecurity]. */
class SshSecurityTest {
    /** Stands in for Android's own `BC`, which knows nothing sshj asks it for. */
    private class CutDownProvider : Provider("BC", 1.0, "stand-in for the platform's provider")

    @Test
    fun `the full provider replaces a cut-down one and serves current key exchanges`() {
        Security.removeProvider("BC")
        Security.addProvider(CutDownProvider())

        SshSecurity.ensureInstalled()

        assertEquals(SshSecurity.PROVIDER_CLASS, Security.getProvider("BC").javaClass.name)
        // What curve25519-sha256, ecdh-sha2-nistp256 and ssh-ed25519 host keys need.
        assertNotNull(KeyAgreement.getInstance("X25519", "BC"))
        assertNotNull(KeyAgreement.getInstance("ECDH", "BC"))
        assertNotNull(KeyFactory.getInstance("Ed25519", "BC"))
        assertEquals("BC", SecurityUtils.getSecurityProvider())
        // Before 1.85 an RSA signature with a wrong hash could pass (CVE-2026-12860). sshj still asks for 1.80.
        val version = Security.getProvider("BC").info.substringAfter(" v").split('.').map { it.toInt() }
        assertTrue("Bouncy Castle $version", version[0] > 1 || version[1] >= 85)
    }
}
