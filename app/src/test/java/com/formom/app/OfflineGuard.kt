package com.formom.app

import java.net.NetPermission
import java.net.SocketPermission
import java.security.Permission

/**
 * Blocks remote network access for the rest of the JVM so tests can prove that model setup
 * works offline. Localhost stays allowed because the Gradle test worker may use it to report
 * results; every remote host, DNS lookup and socket permission is denied with SecurityException.
 */
@Suppress("DEPRECATION")
object OfflineGuard {
    @Volatile
    var installed: Boolean = false
        private set

    @Synchronized
    fun install() {
        if (installed) return
        val manager = object : SecurityManager() {
            override fun checkPermission(perm: Permission) {
                when (perm) {
                    is NetPermission -> throw SecurityException("Network access is blocked in offline tests: $perm")
                    is SocketPermission -> {
                        val host = perm.name.substringBefore(':')
                        if (host != "localhost" && host != "127.0.0.1" && host != "::1") {
                            throw SecurityException("Network access is blocked in offline tests: $perm")
                        }
                    }
                }
            }

            override fun checkPermission(perm: Permission, context: Any?) {
                checkPermission(perm)
            }
        }
        System.setSecurityManager(manager)
        installed = true
    }
}
