package org.linphone.core

import java.io.File
import java.lang.reflect.Proxy
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class SbcMediaProfileTest {
    private inline fun <reified T> sdkStub(crossinline read: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            read(method.name, args ?: emptyArray())
        } as T

    private fun route(transport: TransportType, secure: Boolean = false): Address = sdkStub { name, _ ->
        when (name) {
            "getSecure" -> secure
            "getTransport" -> transport
            else -> error(name)
        }
    }

    @Test
    fun onlyExplicitProfileMarkerEnablesMandatorySdes() {
        for (value in listOf("", "tls", "unknown", "sdes_srtp_required")) {
            val account = sdkStub<AccountParams> { name, args ->
                check(name == "getCustomParam" && args.single() == "mytel_secure_media_profile")
                value
            }
            org.junit.Assert.assertEquals(value == "sdes_srtp_required", SbcMediaProfile.enabled(account))
        }
    }

    @Test
    fun registrarAndEveryOutboundHopMustUseTls() {
        fun eligible(server: Address?, vararg routes: Address): Boolean {
            val account = sdkStub<AccountParams> { name, _ ->
                when (name) {
                    "getServerAddress" -> server
                    "getRoutesAddresses" -> routes
                    else -> error(name)
                }
            }
            return SbcMediaProfile.usesTls(account)
        }
        val tls = route(TransportType.Tls)
        val udp = route(TransportType.Udp)
        assertTrue(eligible(tls))
        assertTrue(eligible(tls, tls, route(TransportType.Tls, secure = true)))
        assertFalse(eligible(null, tls))
        assertFalse(eligible(udp, tls))
        assertFalse(eligible(tls, tls, udp))
    }

    @Test
    fun serverCertificateAndHostnameVerificationAreBothRequired() {
        fun eligible(certificate: Boolean, hostname: Boolean): Boolean {
            val config = sdkStub<Config> { name, args ->
                check(name == "getBool" && args[0] == "sip" && args[2] == true)
                when (args[1]) {
                    "verify_server_certs" -> certificate
                    "verify_server_cn" -> hostname
                    else -> error("Unexpected certificate setting")
                }
            }
            return SbcMediaProfile.verifiesServer(sdkStub { name, _ ->
                check(name == "getConfig")
                config
            })
        }
        assertTrue(eligible(true, true))
        assertFalse(eligible(true, false))
        assertFalse(eligible(false, true))
    }

    @Test
    fun addingAnAccountDoesNotReconfigureDeviceMediaProtection() {
        val asset = "src/main/assets/assistant_third_party_default_values"
        val file = listOf(File(asset), File("app", asset)).first { it.isFile }
        val sections = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            .getElementsByTagName("section")
        for (index in 0 until sections.length) {
            val section = sections.item(index) as Element
            if (section.getAttribute("name") != "sip") continue
            val entries = section.getElementsByTagName("entry")
            for (entryIndex in 0 until entries.length) {
                val key = (entries.item(entryIndex) as Element).getAttribute("name")
                assertFalse(key in setOf("media_encryption", "media_encryption_mandatory"))
            }
        }
    }
}
