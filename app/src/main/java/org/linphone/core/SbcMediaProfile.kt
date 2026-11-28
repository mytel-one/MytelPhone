package org.linphone.core

/** This account marker is also consumed by the native media session before SDP negotiation. */
internal object SbcMediaProfile {
    const val KEY = "mytel_secure_media_profile"
    const val REQUIRED = "sdes_srtp_required"

    fun enabled(params: AccountParams) = params.getCustomParam(KEY) == REQUIRED

    fun verifiesServer(core: Core) =
        core.config.getBool("sip", "verify_server_certs", true) && core.config.getBool("sip", "verify_server_cn", true)

    // Bind requests to the same TLS path as REGISTER, including calls to an explicit SIP URI.
    fun prepareTlsRoute(params: AccountParams): Boolean {
        if (!usesTls(params)) return false
        return params.routesAddresses.isNotEmpty() ||
            params.setRoutesAddresses(arrayOf(requireNotNull(params.serverAddress).clone())) == 0
    }

    fun usesTls(params: AccountParams): Boolean {
        val server = params.serverAddress ?: return false
        return (listOf(server) + params.routesAddresses).all { it.secure || it.transport == TransportType.Tls }
    }
}
