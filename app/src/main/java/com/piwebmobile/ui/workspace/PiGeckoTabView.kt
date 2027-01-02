// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Reusable single-[GeckoView] Composable wrapper attaching the active [GeckoSession]
 * without closing inactive sessions, paired with `imePadding()` and [WebPromptHost] dialogs/SAF pickers.
 */
package com.piwebmobile.ui.workspace

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.piwebmobile.browser.ActiveWebPrompt
import com.piwebmobile.browser.WebPromptController
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebTextFieldColors
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * Composable wrapper around a single reusable GeckoView attached to the currently
 * selected GeckoSession.
 *
 * - Never closes the underlying GeckoSession on tab switch or recomposition,
 *   preserving DOM state, scroll position, and live SharedWorker streams.
 * - Adapts IME keyboard padding cleanly for Pi-Web chat inputs.
 * - Handles GeckoView PromptDelegate dialogs and SAF file uploads.
 */
@Composable
fun PiGeckoTabView(
    session: GeckoSession?,
    isLoading: Boolean,
    progress: Int,
    promptController: WebPromptController,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activePrompt by promptController.activePrompt.collectAsState()
    var geckoViewRef by remember { mutableStateOf<GeckoView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            geckoViewRef?.releaseSession()
            geckoViewRef = null
        }
    }

    LaunchedEffect(session, isLoading) {
        val view = geckoViewRef
        if (session != null && !isLoading && view != null) {
            view.post {
                view.invalidate()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GeckoView(ctx).apply {
                    // Use TextureView so Gecko renders directly inside Compose's hardware-accelerated
                    // view hierarchy without SurfaceView hole-punching / first-paint white cover stalls.
                    setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    geckoViewRef = this
                    if (session != null) {
                        setSession(session)
                        post {
                            requestFocus()
                            session.setFocused(true)
                            invalidate()
                        }
                    }
                }
            },
            update = { view ->
                geckoViewRef = view
                if (session == null) {
                    if (view.session != null) {
                        view.releaseSession()
                    }
                } else if (view.session !== session) {
                    view.setSession(session)
                    view.post {
                        view.requestFocus()
                        session.setFocused(true)
                        view.invalidate()
                    }
                }
            },
        )

        if (isLoading && progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
            )
        }
    }

    WebPromptHost(
        activePrompt = activePrompt,
        promptController = promptController,
        context = context,
    )
}

@Composable
private fun WebPromptHost(
    activePrompt: ActiveWebPrompt?,
    promptController: WebPromptController,
    context: android.content.Context,
) {
    val s = LocalAppStrings.current
    val singleFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        promptController.completeFilePicker(context, listOfNotNull(uri))
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        promptController.completeFilePicker(context, uris)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        promptController.completeFilePicker(context, listOfNotNull(uri))
    }

    LaunchedEffect(activePrompt) {
        val filePrompt = activePrompt as? ActiveWebPrompt.FilePicker ?: return@LaunchedEffect
        val mimeTypes = filePrompt.prompt.mimeTypes
            ?.filter { it.isNotBlank() }
            ?.toTypedArray()
            ?.takeIf { it.isNotEmpty() }
            ?: arrayOf("*/*")

        when (filePrompt.prompt.type) {
            GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE ->
                multiFilePicker.launch(mimeTypes)

            GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER ->
                folderPicker.launch(null)

            else ->
                singleFilePicker.launch(mimeTypes)
        }
    }

    when (activePrompt) {
        null, is ActiveWebPrompt.FilePicker -> Unit

        is ActiveWebPrompt.Alert -> {
            AlertDialog(
                onDismissRequest = { promptController.dismissCurrent() },
                shape = PiWebSharpShape,
                title = { Text(activePrompt.prompt.title?.takeIf { it.isNotBlank() } ?: s.promptAlertTitle) },
                text = { Text(activePrompt.prompt.message.orEmpty()) },
                confirmButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmAlert() }) {
                        Text(s.ok)
                    }
                },
            )
        }

        is ActiveWebPrompt.Confirm -> {
            AlertDialog(
                onDismissRequest = { promptController.dismissCurrent() },
                shape = PiWebSharpShape,
                title = { Text(activePrompt.prompt.title?.takeIf { it.isNotBlank() } ?: s.promptConfirmTitle) },
                text = { Text(activePrompt.prompt.message.orEmpty()) },
                confirmButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmButton(true) }) {
                        Text(s.ok)
                    }
                },
                dismissButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmButton(false) }) {
                        Text(s.cancel)
                    }
                },
            )
        }

        is ActiveWebPrompt.TextInput -> {
            var inputText by remember(activePrompt) {
                mutableStateOf(activePrompt.prompt.defaultValue.orEmpty())
            }
            AlertDialog(
                onDismissRequest = { promptController.dismissCurrent() },
                shape = PiWebSharpShape,
                title = { Text(activePrompt.prompt.title?.takeIf { it.isNotBlank() } ?: s.promptInputTitle) },
                text = {
                    Column {
                        if (!activePrompt.prompt.message.isNullOrBlank()) {
                            Text(
                                text = activePrompt.prompt.message!!,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            singleLine = true,
                            shape = PiWebSharpShape,
                            colors = piWebTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmText(inputText) }) {
                        Text(s.ok)
                    }
                },
                dismissButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.dismissCurrent() }) {
                        Text(s.cancel)
                    }
                },
            )
        }

        is ActiveWebPrompt.BeforeUnload -> {
            AlertDialog(
                onDismissRequest = { promptController.confirmBeforeUnload(false) },
                shape = PiWebSharpShape,
                title = { Text(s.beforeUnloadTitle) },
                text = { Text(s.beforeUnloadMessage) },
                confirmButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmBeforeUnload(true) }) {
                        Text(s.beforeUnloadLeave)
                    }
                },
                dismissButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.confirmBeforeUnload(false) }) {
                        Text(s.beforeUnloadStay)
                    }
                },
            )
        }

        is ActiveWebPrompt.Choice -> {
            val isMulti = activePrompt.prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            val flatChoices = remember(activePrompt) {
                flattenChoices(activePrompt.prompt.choices)
            }
            val selectedIds = remember(activePrompt) {
                mutableStateListOf<String>().apply {
                    flatChoices.filter { it.selected }.forEach { add(it.id) }
                }
            }

            AlertDialog(
                onDismissRequest = { promptController.dismissCurrent() },
                shape = PiWebSharpShape,
                title = { Text(activePrompt.prompt.title?.takeIf { it.isNotBlank() } ?: s.promptChoiceTitle) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        flatChoices.forEach { choice ->
                            if (!choice.separator) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                ) {
                                    if (isMulti) {
                                        val checked = choice.id in selectedIds
                                        Checkbox(
                                            checked = checked,
                                            enabled = !choice.disabled,
                                            onCheckedChange = { nowChecked ->
                                                if (nowChecked) {
                                                    if (choice.id !in selectedIds) selectedIds.add(choice.id)
                                                } else {
                                                    selectedIds.remove(choice.id)
                                                }
                                            },
                                        )
                                    } else {
                                        RadioButton(
                                            selected = selectedIds.firstOrNull() == choice.id,
                                            enabled = !choice.disabled,
                                            onClick = {
                                                selectedIds.clear()
                                                selectedIds.add(choice.id)
                                                promptController.confirmChoice(arrayOf(choice.id))
                                            },
                                        )
                                    }
                                    Text(
                                        text = choice.label,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    if (isMulti) {
                        TextButton(
                            shape = PiWebSharpShape,
                            onClick = { promptController.confirmChoice(selectedIds.toTypedArray()) },
                        ) {
                            Text(s.ok)
                        }
                    }
                },
                dismissButton = {
                    TextButton(shape = PiWebSharpShape, onClick = { promptController.dismissCurrent() }) {
                        Text(s.cancel)
                    }
                },
            )
        }
    }
}

private fun flattenChoices(
    choices: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>,
): List<GeckoSession.PromptDelegate.ChoicePrompt.Choice> {
    val result = mutableListOf<GeckoSession.PromptDelegate.ChoicePrompt.Choice>()
    for (item in choices) {
        val children = item.items
        if (children != null && children.isNotEmpty()) {
            result.addAll(flattenChoices(children))
        } else {
            result.add(item)
        }
    }
    return result
}
