package io.github.mbaliga.fylz.network

import java.security.Provider
import java.security.Security

/**
 * Puts the full Bouncy Castle provider behind the name `BC` before SFTP uses it.
 *
 * sshj asks for its key exchanges and ciphers from the provider registered as `BC`. Android already
 * registers one by that name, a cut-down copy without X25519, Ed25519 or most ECDH, and sshj sees the
 * name taken and never adds its own. Every connection to a current OpenSSH server then fails during
 * the handshake. Replacing it is the documented way round this; the full provider goes last in the
 * list, so TLS and everything else keep using Android's own providers.
 */
internal object SshSecurity {
    const val PROVIDER_CLASS = "org.bouncycastle.jce.provider.BouncyCastleProvider"
    private const val PROVIDER_NAME = "BC"

    private val installed: Unit by lazy {
        val current = Security.getProvider(PROVIDER_NAME)
        if (current?.javaClass?.name != PROVIDER_CLASS) {
            // By name, because the library reaches this app only at run time, through sshj.
            // proguard-rules.pro keeps it.
            val full = Class.forName(PROVIDER_CLASS).getDeclaredConstructor().newInstance() as Provider
            Security.removeProvider(PROVIDER_NAME)
            Security.addProvider(full)
        }
    }

    fun ensureInstalled() = installed
}
