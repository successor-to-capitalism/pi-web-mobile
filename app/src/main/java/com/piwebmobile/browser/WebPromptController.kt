// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Bridges GeckoView [GeckoSession.PromptDelegate] callbacks (Alert, Confirm, Text, Choice,
 * BeforeUnload, FilePicker, and loopback Basic Auth) to Jetpack Compose dialogs and Android SAF.
 */
package com.piwebmobile.browser

import android.content.Context
import android.net.Uri
import com.piwebmobile.BuildConfig
import com.piwebmobile.engine.AuthSecretManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate

sealed interface ActiveWebPrompt {
    val result: GeckoResult<PromptDelegate.PromptResponse>

    data class Alert(
        val prompt: PromptDelegate.AlertPrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt

    data class Confirm(
        val prompt: PromptDelegate.ButtonPrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt

    data class TextInput(
        val prompt: PromptDelegate.TextPrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt

    data class Choice(
        val prompt: PromptDelegate.ChoicePrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt

    data class BeforeUnload(
        val prompt: PromptDelegate.BeforeUnloadPrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt

    data class FilePicker(
        val prompt: PromptDelegate.FilePrompt,
        override val result: GeckoResult<PromptDelegate.PromptResponse>,
    ) : ActiveWebPrompt
}

/**
 * Stateful bridge turning GeckoSession PromptDelegate callbacks into Compose dialogs
 * and Android SAF file pickers.
 */
class WebPromptController(
    private val authSecretManager: AuthSecretManager,
) : PromptDelegate {
    private val _activePrompt = MutableStateFlow<ActiveWebPrompt?>(null)
    val activePrompt: StateFlow<ActiveWebPrompt?> = _activePrompt.asStateFlow()

    override fun onAlertPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.AlertPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.Alert(prompt, res) }
    }

    override fun onButtonPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.ButtonPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.Confirm(prompt, res) }
    }

    override fun onTextPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.TextPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.TextInput(prompt, res) }
    }

    override fun onChoicePrompt(
        session: GeckoSession,
        prompt: PromptDelegate.ChoicePrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.Choice(prompt, res) }
    }

    override fun onBeforeUnloadPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.BeforeUnloadPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.BeforeUnload(prompt, res) }
    }

    override fun onFilePrompt(
        session: GeckoSession,
        prompt: PromptDelegate.FilePrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        return enqueuePrompt { res -> ActiveWebPrompt.FilePicker(prompt, res) }
    }

    override fun onAuthPrompt(
        session: GeckoSession,
        prompt: PromptDelegate.AuthPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        val uri = prompt.authOptions.uri.orEmpty()
        val isLocalPiWeb = uri.startsWith("http://${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}") ||
            uri.startsWith("http://localhost:${BuildConfig.PI_WEB_PORT}")
        val alreadyFailed = (prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED) != 0

        if (isLocalPiWeb && !alreadyFailed) {
            val secret = authSecretManager.getOrCreateSecret()
            return GeckoResult.fromValue(
                prompt.confirm(AuthSecretManager.PI_WEB_AUTH_USERNAME, secret),
            )
        }
        return GeckoResult.fromValue(prompt.dismiss())
    }

    fun dismissCurrent() {
        val current = _activePrompt.value ?: return
        _activePrompt.value = null
        val response = when (current) {
            is ActiveWebPrompt.Alert -> current.prompt.dismiss()
            is ActiveWebPrompt.Confirm -> current.prompt.dismiss()
            is ActiveWebPrompt.TextInput -> current.prompt.dismiss()
            is ActiveWebPrompt.Choice -> current.prompt.dismiss()
            is ActiveWebPrompt.BeforeUnload -> current.prompt.confirm(AllowOrDeny.DENY)
            is ActiveWebPrompt.FilePicker -> current.prompt.dismiss()
        }
        current.result.complete(response)
    }

    fun confirmAlert() {
        val current = _activePrompt.value as? ActiveWebPrompt.Alert ?: return
        _activePrompt.value = null
        current.result.complete(current.prompt.dismiss())
    }

    fun confirmButton(positive: Boolean) {
        val current = _activePrompt.value as? ActiveWebPrompt.Confirm ?: return
        _activePrompt.value = null
        val type = if (positive) {
            PromptDelegate.ButtonPrompt.Type.POSITIVE
        } else {
            PromptDelegate.ButtonPrompt.Type.NEGATIVE
        }
        current.result.complete(current.prompt.confirm(type))
    }

    fun confirmText(value: String) {
        val current = _activePrompt.value as? ActiveWebPrompt.TextInput ?: return
        _activePrompt.value = null
        current.result.complete(current.prompt.confirm(value))
    }

    fun confirmChoice(selectedIds: Array<String>) {
        val current = _activePrompt.value as? ActiveWebPrompt.Choice ?: return
        _activePrompt.value = null
        val resp = if (current.prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
            current.prompt.confirm(selectedIds)
        } else {
            val first = selectedIds.firstOrNull()
            if (first != null) current.prompt.confirm(first) else current.prompt.dismiss()
        }
        current.result.complete(resp)
    }

    fun confirmBeforeUnload(allow: Boolean) {
        val current = _activePrompt.value as? ActiveWebPrompt.BeforeUnload ?: return
        _activePrompt.value = null
        current.result.complete(
            current.prompt.confirm(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY),
        )
    }

    fun completeFilePicker(context: Context, uris: List<Uri>) {
        val current = _activePrompt.value as? ActiveWebPrompt.FilePicker ?: return
        _activePrompt.value = null
        if (uris.isEmpty()) {
            current.result.complete(current.prompt.dismiss())
            return
        }
        val response = try {
            when (current.prompt.type) {
                PromptDelegate.FilePrompt.Type.MULTIPLE ->
                    current.prompt.confirm(context.applicationContext, uris.toTypedArray())

                else ->
                    current.prompt.confirm(context.applicationContext, uris.first())
            }
        } catch (_: Throwable) {
            current.prompt.dismiss()
        }
        current.result.complete(response)
    }

    private fun enqueuePrompt(
        factory: (GeckoResult<PromptDelegate.PromptResponse>) -> ActiveWebPrompt,
    ): GeckoResult<PromptDelegate.PromptResponse> {
        // Dismiss any stale prompt before showing a new one
        if (_activePrompt.value != null) {
            dismissCurrent()
        }
        val result = GeckoResult<PromptDelegate.PromptResponse>()
        _activePrompt.value = factory(result)
        return result
    }
}
