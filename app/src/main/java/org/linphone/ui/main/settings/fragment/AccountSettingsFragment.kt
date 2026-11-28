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
package org.linphone.ui.main.settings.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.UiThread
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import org.linphone.R
import org.linphone.core.tools.Log
import org.linphone.databinding.AccountSettingsFragmentBinding
import org.linphone.ui.GenericActivity
import org.linphone.ui.main.fragment.GenericMainFragment
import org.linphone.utils.PasswordDialogModel
import org.linphone.ui.main.settings.viewmodel.AccountSettingsViewModel
import org.linphone.utils.DialogUtils
import org.linphone.utils.Event
import org.linphone.utils.ReceiveAudioJitterBuffer

@UiThread
class AccountSettingsFragment : GenericMainFragment() {
    companion object {
        private const val TAG = "[Account Settings Fragment]"
    }

    private lateinit var binding: AccountSettingsFragmentBinding

    private val args: AccountSettingsFragmentArgs by navArgs()

    private lateinit var viewModel: AccountSettingsViewModel

    private val chooseClientIdentity = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            DialogUtils.showSipClientCertificatePassword(requireContext()) {
                viewModel.importClientCertificate(uri, it)
            }
        }
    }

    override fun goBack(): Boolean {
        try {
            return findNavController().popBackStack()
        } catch (ise: IllegalStateException) {
            Log.e("$TAG Can't go back popping back stack: $ise")
        }
        return false
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = AccountSettingsFragmentBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        postponeEnterTransition()
        super.onViewCreated(view, savedInstanceState)

        binding.lifecycleOwner = viewLifecycleOwner

        viewModel = ViewModelProvider(this)[AccountSettingsViewModel::class.java]
        binding.viewModel = viewModel
        observeToastEvents(viewModel)

        val identity = args.accountIdentity
        Log.i("$TAG Looking up for account with identity address [$identity]")
        viewModel.findAccountMatchingIdentity(identity)

        binding.setBackClickListener {
            goBack()
        }

        binding.setUpdatePasswordClickListener {
            showUpdatePasswordDialog()
        }

        binding.setOutboundProxyTooltipClickListener {
            showOutboundProxyInfoDialog()
        }

        viewModel.receiveAudioJitterBuffer.observe(viewLifecycleOwner) { milliseconds ->
            binding.receiveAudioJitterBuffer.isEnabled = milliseconds != null
            if (milliseconds != null) {
                val value = if (milliseconds == ReceiveAudioJitterBuffer.AUTOMATIC) {
                    getString(R.string.mytel_audio_jitter_buffer_auto)
                } else {
                    getString(R.string.mytel_audio_jitter_buffer_value, milliseconds)
                }
                binding.receiveAudioJitterBuffer.text = getString(R.string.mytel_audio_jitter_buffer_row, value)
            }
        }
        binding.receiveAudioJitterBuffer.setOnClickListener {
            viewModel.receiveAudioJitterBuffer.value?.let(::showReceiveAudioJitterBufferDialog)
        }

        binding.importClientCertificate.setOnClickListener {
            chooseClientIdentity.launch(arrayOf("*/*"))
        }

        binding.removeClientCertificate.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.mytel_client_certificate_remove)
                .setMessage(R.string.mytel_client_certificate_remove_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.mytel_client_certificate_remove) { _, _ ->
                    viewModel.removeClientCertificate()
                }
                .show()
        }

        viewModel.accountFoundEvent.observe(viewLifecycleOwner) {
            it.consume { found ->
                if (found) {
                    (view.parent as? ViewGroup)?.doOnPreDraw {
                        startPostponedEnterTransition()
                    }
                } else {
                    Log.e(
                        "$TAG Failed to find an account matching this identity address [$identity]"
                    )
                    val message = getString(R.string.account_failed_to_find_identity_toast)
                    val icon = R.drawable.warning_circle
                    (requireActivity() as GenericActivity).showRedToast(message, icon)
                    goBack()
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()

        viewModel.saveChanges()
        // It is possible some value have changed, causing some menu to appear or disappear
        sharedViewModel.forceUpdateAvailableNavigationItems.value = Event(true)
    }

    private fun showUpdatePasswordDialog() {
        val model = PasswordDialogModel()
        val dialog = DialogUtils.getUpdatePasswordDialog(requireContext(), model)

        model.dismissEvent.observe(viewLifecycleOwner) {
            it.consume {
                dialog.dismiss()
            }
        }

        model.confirmEvent.observe(viewLifecycleOwner) {
            it.consume { password ->
                viewModel.updateAccountPassword(password)
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    private fun showOutboundProxyInfoDialog() {
        val dialog = DialogUtils.getAccountOutboundProxyHelpDialog(requireActivity())
        dialog.show()
    }

    private fun showReceiveAudioJitterBufferDialog(milliseconds: Int) {
        val content = layoutInflater.inflate(R.layout.mytel_audio_jitter_buffer_dialog, null)
        val modes = content.findViewById<RadioGroup>(R.id.jitter_buffer_mode)
        val input = content.findViewById<View>(R.id.jitter_buffer_input)
        val millisecondsField = content.findViewById<EditText>(R.id.jitter_buffer_ms)
        val range = getString(
            R.string.mytel_audio_jitter_buffer_range,
            ReceiveAudioJitterBuffer.MIN_MS,
            ReceiveAudioJitterBuffer.MAX_MS
        )
        millisecondsField.hint = getString(R.string.mytel_audio_jitter_buffer_value, 80)
        modes.setOnCheckedChangeListener { _, checked ->
            input.visibility = if (checked == R.id.jitter_buffer_manual) View.VISIBLE else View.GONE
        }
        if (milliseconds == ReceiveAudioJitterBuffer.AUTOMATIC) {
            modes.check(R.id.jitter_buffer_automatic)
        } else {
            modes.check(R.id.jitter_buffer_manual)
            millisecondsField.setText(milliseconds.toString())
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.mytel_audio_jitter_buffer_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.mytel_audio_jitter_buffer_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val selected = if (modes.checkedRadioButtonId == R.id.jitter_buffer_manual) {
                ReceiveAudioJitterBuffer.parseManualInput(millisecondsField.text)
            } else {
                ReceiveAudioJitterBuffer.AUTOMATIC
            }
            if (selected == null) {
                millisecondsField.error = range
                millisecondsField.requestFocus()
            } else {
                viewModel.setReceiveAudioJitterBuffer(selected)
                dialog.dismiss()
            }
        }
    }

}
