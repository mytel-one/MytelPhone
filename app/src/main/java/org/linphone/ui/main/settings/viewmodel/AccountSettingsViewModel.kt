/*
 * Copyright (c) 2010-2023 Belledonne Communications SARL.
 *
 * This file is part of linphone-android
 * (see https://www.linphone.org).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.linphone.ui.main.settings.viewmodel

import android.net.Uri
import androidx.annotation.UiThread
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.R
import org.linphone.contacts.ServerDirectoryManager
import org.linphone.core.AVPFMode
import org.linphone.core.Account
import org.linphone.core.Address
import org.linphone.core.AuthInfo
import org.linphone.core.Core
import org.linphone.core.Factory
import org.linphone.core.NatPolicy
import org.linphone.core.SipClientIdentity
import org.linphone.core.MediaEncryption
import org.linphone.core.SbcMediaProfile
import org.linphone.core.TransportType
import org.linphone.core.tools.Log
import org.linphone.ui.GenericViewModel
import org.linphone.utils.Event
import org.linphone.utils.ReceiveAudioJitterBuffer

class AccountSettingsViewModel
    @UiThread
    constructor() : GenericViewModel() {
    companion object {
        private const val TAG = "[Account Settings ViewModel]"
    }

    val expandAdvancedSettings = MutableLiveData<Boolean>()

    val expandNatPolicySettings = MutableLiveData<Boolean>()

    val isDomainInPushNotificationCompatibleList = MutableLiveData<Boolean>()

    val pushNotificationsAvailable = MutableLiveData<Boolean>()

    val pushNotificationsEnabled = MutableLiveData<Boolean>()

    val imEncryptionMandatoryAvailable = MediatorLiveData<Boolean>()

    val imEncryptionMandatory = MutableLiveData<Boolean>()

    val availableTransports = arrayListOf<String>()

    val sipProxyServer = MutableLiveData<String>()

    val outboundProxyServer = MutableLiveData<String>()

    val stunServer = MutableLiveData<String>()

    val iceEnabled = MutableLiveData<Boolean>()

    val turnEnabled = MutableLiveData<Boolean>()

    val turnUsername = MutableLiveData<String>()

    val turnPassword = MutableLiveData<String>()

    val showTurnPassword = MutableLiveData<Boolean>()

    val avpfEnabled = MutableLiveData<Boolean>()

    val expire = MutableLiveData<String>()

    val conferenceFactoryUri = MutableLiveData<String>()

    val audioVideoConferenceFactoryUri = MutableLiveData<String>()

    val ccmpServerUrl = MutableLiveData<String>()

    val limeServerUrl = MutableLiveData<String>()

    val bundleModeEnabled = MutableLiveData<Boolean>()

    val mwiUri = MutableLiveData<String>()
    val voicemailUri = MutableLiveData<String>()

    val directoryUrl = MutableLiveData<String>()

    val applyPrefix = MutableLiveData<Boolean>()
    val replacePlusBy00 = MutableLiveData<Boolean>()

    val cpimInBasicChatRooms = MutableLiveData<Boolean>()

    val accountFoundEvent = MutableLiveData<Event<Boolean>>()
    val receiveAudioJitterBuffer = MutableLiveData<Int?>()

    val secureSbc = MutableLiveData<Boolean?>()

    val clientCertificateEligible = MutableLiveData(false)

    val clientCertificateStored = MutableLiveData(false)

    val showDeveloperSettings = MutableLiveData<Boolean>()

    val limeAlgorithms = MutableLiveData<String>()

    private lateinit var account: Account
    private lateinit var natPolicy: NatPolicy
    private lateinit var natPolicyAuthInfo: AuthInfo

    init {
        expandAdvancedSettings.value = false
        expandNatPolicySettings.value = false
        showTurnPassword.value = false

        availableTransports.add(TransportType.Udp.name.uppercase(Locale.getDefault()))
        availableTransports.add(TransportType.Tcp.name.uppercase(Locale.getDefault()))
        availableTransports.add(TransportType.Tls.name.uppercase(Locale.getDefault()))

        imEncryptionMandatoryAvailable.addSource(limeServerUrl) {
            imEncryptionMandatoryAvailable.value = isImEncryptionMandatoryAvailable()
        }
        imEncryptionMandatoryAvailable.addSource(conferenceFactoryUri) {
            imEncryptionMandatoryAvailable.value = isImEncryptionMandatoryAvailable()
        }

        showDeveloperSettings.postValue(corePreferences.showDeveloperSettings)
    }

    @UiThread
    fun findAccountMatchingIdentity(identity: String) {
        coreContext.postOnCoreThread { core ->
            val found = core.accountList.find {
                it.params.identityAddress?.asStringUriOnly() == identity
            }
            if (found != null) {
                Log.i("$TAG Found matching account [$found]")
                account = found

                updateClientCertificateStatus(core)

                val params = account.params
                secureSbc.postValue(SbcMediaProfile.enabled(params))
                receiveAudioJitterBuffer.postValue(
                    ReceiveAudioJitterBuffer.fromAccountValue(params.getCustomParam(ReceiveAudioJitterBuffer.ACCOUNT_KEY))
                )
                val pushAvailableForDomain = params.identityAddress?.domain in corePreferences.pushNotificationCompatibleDomains
                isDomainInPushNotificationCompatibleList.postValue(pushAvailableForDomain)
                if (pushAvailableForDomain) {
                    pushNotificationsAvailable.postValue(core.isPushNotificationAvailable)
                    pushNotificationsEnabled.postValue(
                        core.isPushNotificationAvailable && params.pushNotificationAllowed
                    )
                } else {
                    Log.w("$TAG Account isn't on default domain [${corePreferences.defaultDomain}], do not show push notification settings")
                }

                imEncryptionMandatory.postValue(params.instantMessagingEncryptionMandatory)

                sipProxyServer.postValue(params.serverAddress?.asStringUriOnly())
                if (params.routesAddresses.isNotEmpty()) {
                    outboundProxyServer.postValue(params.routesAddresses.first().asStringUriOnly())
                }

                natPolicy = params.natPolicy ?: core.createNatPolicy()
                stunServer.postValue(natPolicy.stunServer)
                iceEnabled.postValue(natPolicy.isIceEnabled)
                turnEnabled.postValue(natPolicy.isTurnEnabled)

                val turnStunUsername = natPolicy.stunServerUsername.orEmpty()
                turnUsername.postValue(turnStunUsername)
                if (turnStunUsername.isNotEmpty()) {
                    val authInfo = core.findAuthInfo(null, turnStunUsername, null)
                    if (authInfo == null) {
                        Log.w("$TAG TURN username not empty but unable to find matching auth info!")
                    } else {
                        natPolicyAuthInfo = authInfo
                        turnPassword.postValue(authInfo.password.orEmpty())
                    }
                }

                avpfEnabled.postValue(account.isAvpfEnabled)

                bundleModeEnabled.postValue(params.isRtpBundleEnabled)

                cpimInBasicChatRooms.postValue(params.isCpimInBasicChatRoomEnabled)

                mwiUri.postValue(params.mwiServerAddress?.asStringUriOnly().orEmpty())
                voicemailUri.postValue(params.voicemailAddress?.asStringUriOnly().orEmpty())

                val accountIdentity = params.identityAddress?.asStringUriOnly().orEmpty()
                directoryUrl.postValue(
                    core.config.getString(
                        "app",
                        ServerDirectoryManager.directoryUrlKey(accountIdentity),
                        ""
                    ).orEmpty()
                )

                applyPrefix.postValue(params.useInternationalPrefixForCallsAndChats)
                replacePlusBy00.postValue(params.isDialEscapePlusEnabled)

                expire.postValue(params.expires.toString())

                conferenceFactoryUri.postValue(params.conferenceFactoryAddress?.asStringUriOnly())

                audioVideoConferenceFactoryUri.postValue(
                    params.audioVideoConferenceFactoryAddress?.asStringUriOnly()
                )

                ccmpServerUrl.postValue(params.ccmpServerUrl)

                limeServerUrl.postValue(params.limeServerUrl)

                limeAlgorithms.postValue(params.limeAlgo)

                accountFoundEvent.postValue(Event(true))
            } else {
                Log.e("$TAG Failed to find account matching identity [$identity]")
                accountFoundEvent.postValue(Event(false))
            }
        }
    }

    @UiThread
    fun saveChanges() {
        coreContext.postOnCoreThread { core ->
            Log.i("$TAG Saving changes...")

            if (::account.isInitialized) {
                val newParams = account.params.clone()

                newParams.pushNotificationAllowed = core.isPushNotificationAvailable && pushNotificationsEnabled.value == true

                newParams.instantMessagingEncryptionMandatory = imEncryptionMandatory.value == true

                val server = sipProxyServer.value.orEmpty()
                if (server.isNotEmpty()) {
                    Log.i("$TAG Proxy server set to [$server]")
                    val serverAddress = core.interpretUrl(server, false)
                    if (serverAddress != null) {
                        newParams.serverAddress = serverAddress
                    } else {
                        Log.e("$TAG Failed to parse proxy server!")
                    }
                }
                val outboundProxy = outboundProxyServer.value.orEmpty()
                if (outboundProxy.isNotEmpty()) {
                    Log.i("$TAG Outbound proxy server set to [$outboundProxy]")
                    val outboundProxyAddress = core.interpretUrl(outboundProxy, false)
                    if (outboundProxyAddress != null) {
                        newParams.setRoutesAddresses(arrayOf(outboundProxyAddress))
                        if (server.isEmpty()) {
                            newParams.serverAddress = outboundProxyAddress
                        }
                    } else {
                        Log.e("$TAG Failed to parse outbound proxy server!")
                    }
                } else {
                    newParams.setRoutesAddresses(arrayOf<Address>())
                }

                if (SbcMediaProfile.enabled(newParams) && !SbcMediaProfile.prepareTlsRoute(newParams)) {
                    showRedToast(R.string.mytel_secure_sbc_tls, R.drawable.warning_circle)
                    return@postOnCoreThread
                }

                if (::natPolicy.isInitialized) {
                    Log.i("$TAG Also applying changes to NAT policy")
                    natPolicy.stunServer = stunServer.value.orEmpty().trim()
                    natPolicy.isStunEnabled = stunServer.value.orEmpty().isNotEmpty()
                    natPolicy.isIceEnabled = iceEnabled.value == true
                    natPolicy.isTurnEnabled = turnEnabled.value == true
                    val stunTurnUsername = turnUsername.value.orEmpty().trim()
                    natPolicy.stunServerUsername = stunTurnUsername
                    newParams.natPolicy = natPolicy

                    if (::natPolicyAuthInfo.isInitialized) {
                        if (stunTurnUsername.isEmpty()) {
                            Log.i(
                                "$TAG NAT policy TURN username is now empty, removing existing auth info"
                            )
                            core.removeAuthInfo(natPolicyAuthInfo)
                        } else {
                            Log.i("$TAG Found NAT policy auth info, updating it")
                            natPolicyAuthInfo.username = stunTurnUsername
                            natPolicyAuthInfo.password = turnPassword.value.orEmpty()
                        }
                    } else if (stunTurnUsername.isNotEmpty()) {
                        Log.i("$TAG No NAT policy auth info found, creating it with")
                        val authInfo = Factory.instance().createAuthInfo(
                            stunTurnUsername,
                            null,
                            turnPassword.value.orEmpty(),
                            null,
                            null,
                            null
                        )
                        core.addAuthInfo(authInfo)
                    }
                }

                newParams.avpfMode = if (avpfEnabled.value == true) AVPFMode.Enabled else AVPFMode.Disabled

                newParams.isRtpBundleEnabled = bundleModeEnabled.value == true

                newParams.isCpimInBasicChatRoomEnabled = cpimInBasicChatRooms.value == true

                val mwi = mwiUri.value.orEmpty().trim()
                if (mwi.isNotEmpty()) {
                    val mwiAddress = core.interpretUrl(mwi, false)
                    newParams.mwiServerAddress = mwiAddress
                } else {
                    newParams.mwiServerAddress = null
                }

                val voicemail = voicemailUri.value.orEmpty().trim()
                if (voicemail.isNotEmpty()) {
                    val voicemailAddress = core.interpretUrl(voicemail, false)
                    newParams.voicemailAddress = voicemailAddress
                } else {
                    newParams.voicemailAddress = null
                }

                val expire = expire.value.orEmpty()
                val expireInt = if (expire.isEmpty()) {
                    31536000
                } else {
                    try {
                        expire.toInt()
                    } catch (_: NumberFormatException) {
                        31536000
                    }
                }
                newParams.expires = expireInt

                val conferenceUri = conferenceFactoryUri.value.orEmpty()
                if (conferenceUri.isNotEmpty()) {
                    val conferenceFactoryAddress = core.interpretUrl(conferenceUri, false)
                    newParams.conferenceFactoryAddress = conferenceFactoryAddress
                } else {
                    newParams.conferenceFactoryAddress = null
                }

                val audioVideoConferenceUri = audioVideoConferenceFactoryUri.value.orEmpty()
                if (audioVideoConferenceUri.isNotEmpty()) {
                    val audioVideoConferenceFactoryAddress = core.interpretUrl(
                        audioVideoConferenceUri,
                        false
                    )
                    newParams.audioVideoConferenceFactoryAddress =
                        audioVideoConferenceFactoryAddress
                } else {
                    newParams.audioVideoConferenceFactoryAddress = null
                }

                newParams.ccmpServerUrl = ccmpServerUrl.value.orEmpty().trim()
                newParams.limeServerUrl = limeServerUrl.value.orEmpty().trim()
                newParams.limeAlgo = limeAlgorithms.value.orEmpty().trim()

                newParams.useInternationalPrefixForCallsAndChats = applyPrefix.value == true
                newParams.isDialEscapePlusEnabled = replacePlusBy00.value == true

                val oldParams = account.params
                val routeChanged = oldParams.serverAddress?.asStringUriOnly() != newParams.serverAddress?.asStringUriOnly() ||
                    oldParams.routesAddresses.map { it.asStringUriOnly() } !=
                    newParams.routesAddresses.map { it.asStringUriOnly() }
                if (routeChanged) {
                    coreContext.sipClientCertificates.clearBeforeAccountEdit(account)
                }
                account.params = newParams
                coreContext.sipClientCertificates.clearChangedAccounts(core)
                if (routeChanged) coreContext.sipClientCertificates.restore(core)
                updateClientCertificateStatus(core)

                val accountIdentity = account.params.identityAddress?.asStringUriOnly().orEmpty()
                val directoryUrlValue = directoryUrl.value.orEmpty().trim()
                core.config.setString(
                    "app",
                    ServerDirectoryManager.directoryUrlKey(accountIdentity),
                    directoryUrlValue
                )
                Log.i("$TAG Directory URL for [$accountIdentity] set to [$directoryUrlValue], refreshing")
                coreContext.serverDirectoryManager.refresh()
                Log.i("$TAG Changes have been saved")
            }
        }
    }

    @UiThread
    fun isImEncryptionMandatoryAvailable(): Boolean {
        return limeServerUrl.value.orEmpty().isNotEmpty() && conferenceFactoryUri.value.orEmpty().isNotEmpty()
    }

    @UiThread
    fun toggleNatPolicySettingsExpand() {
        expandNatPolicySettings.value = expandNatPolicySettings.value == false
    }

    @UiThread
    fun toggleAdvancedSettingsExpand() {
        expandAdvancedSettings.value = expandAdvancedSettings.value == false
    }

    @UiThread
    fun toggleSecureSbc() {
        val previous = secureSbc.value ?: return
        secureSbc.value = null
        coreContext.postOnCoreThread { core ->
            if (!::account.isInitialized || core.accountList.none { it.nativePointer == account.nativePointer }) {
                secureSbc.postValue(previous)
                return@postOnCoreThread
            }
            val original = account.params
            val changed = original.clone()
            when {
                !previous && !SbcMediaProfile.prepareTlsRoute(changed) ->
                    showRedToast(R.string.mytel_secure_sbc_tls, R.drawable.warning_circle)
                !previous && !SbcMediaProfile.verifiesServer(core) ->
                    showRedToast(R.string.mytel_secure_sbc_verification, R.drawable.warning_circle)
                !previous && !core.isMediaEncryptionSupported(MediaEncryption.SRTP) ->
                    showRedToast(R.string.mytel_secure_sbc_unavailable, R.drawable.warning_circle)
                else -> {
                    changed.addCustomParam(SbcMediaProfile.KEY, if (previous) "" else SbcMediaProfile.REQUIRED)
                    if (account.setParams(changed) != 0 || core.configSync() != 0) {
                        account.setParams(original)
                        core.configSync()
                        showRedToast(R.string.mytel_secure_sbc_save_error, R.drawable.warning_circle)
                    }
                }
            }
            secureSbc.postValue(SbcMediaProfile.enabled(account.params))
        }
    }

    @UiThread
    fun setReceiveAudioJitterBuffer(milliseconds: Int) {
        if (milliseconds != ReceiveAudioJitterBuffer.AUTOMATIC && !ReceiveAudioJitterBuffer.isManualValue(milliseconds)) return
        val before = receiveAudioJitterBuffer.value ?: return
        if (before == milliseconds) return
        receiveAudioJitterBuffer.value = null

        coreContext.postOnCoreThread { core ->
            if (!::account.isInitialized || core.accountList.none { it.nativePointer == account.nativePointer }) {
                receiveAudioJitterBuffer.postValue(before)
                showRedToast(R.string.mytel_audio_jitter_buffer_save_error, R.drawable.warning_circle)
                return@postOnCoreThread
            }

            val previousParams = account.params
            val params = previousParams.clone()
            params.addCustomParam(ReceiveAudioJitterBuffer.ACCOUNT_KEY, milliseconds.toString())
            if (account.setParams(params) != 0 || core.configSync() != 0) {
                account.setParams(previousParams.clone())
                core.configSync()
                showRedToast(R.string.mytel_audio_jitter_buffer_save_error, R.drawable.warning_circle)
            }
            receiveAudioJitterBuffer.postValue(
                ReceiveAudioJitterBuffer.fromAccountValue(account.params.getCustomParam(ReceiveAudioJitterBuffer.ACCOUNT_KEY))
            )
        }
    }

    @UiThread
    fun updateAccountPassword(newPassword: String) {
        coreContext.postOnCoreThread { core ->
            if (::account.isInitialized) {
                val authInfo = account.findAuthInfo()
                if (authInfo != null) {
                    Log.i(
                        "$TAG Updating password for username [${authInfo.username}] using auth info [$authInfo]"
                    )
                    coreContext.sipClientCertificates.clearBeforeAccountEdit(account)
                    authInfo.password = newPassword
                    core.addAuthInfo(authInfo)
                    coreContext.sipClientCertificates.restore(core)
                    core.refreshRegisters()
                } else {
                    Log.w(
                        "$TAG Failed to find auth info for account [${account.params.identityAddress?.asStringUriOnly()}]"
                    )
                }
            }
        }
    }

    @UiThread
    fun toggleShowTurnPassword() {
        showTurnPassword.value = showTurnPassword.value == false
    }

    @UiThread
    fun importClientCertificate(uri: Uri, password: CharArray) {
        viewModelScope.launch(Dispatchers.IO) {
            val identity = try {
                SipClientIdentity.fromDocument(coreContext.context.contentResolver, uri, password)
            } catch (_: Exception) {
                showRedToast(R.string.mytel_client_certificate_import_failed, R.drawable.warning_circle)
                return@launch
            }

            coreContext.postOnCoreThread { core ->
                if (!::account.isInitialized || core.accountList.none { it.nativePointer == account.nativePointer }) {
                    return@postOnCoreThread
                }
                try {
                    coreContext.sipClientCertificates.install(core, account, identity)
                    updateClientCertificateStatus(core)
                    account.refreshRegister()
                    showGreenToast(R.string.mytel_client_certificate_installed, R.drawable.lock_key)
                } catch (_: Exception) {
                    showRedToast(R.string.mytel_client_certificate_save_failed, R.drawable.warning_circle)
                }
            }
        }
    }

    @UiThread
    fun removeClientCertificate() {
        coreContext.postOnCoreThread { core ->
            if (!::account.isInitialized || core.accountList.none { it.nativePointer == account.nativePointer }) {
                return@postOnCoreThread
            }
            try {
                coreContext.sipClientCertificates.remove(account)
                updateClientCertificateStatus(core)
                showGreenToast(R.string.mytel_client_certificate_removed, R.drawable.lock_key)
            } catch (_: Exception) {
                showRedToast(R.string.mytel_client_certificate_save_failed, R.drawable.warning_circle)
            }
        }
    }

    private fun updateClientCertificateStatus(core: Core) {
        val status = coreContext.sipClientCertificates.status(core, account)
        clientCertificateEligible.postValue(status.eligible)
        clientCertificateStored.postValue(status.stored)
    }
}
