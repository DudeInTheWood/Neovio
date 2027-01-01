@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.searchsources.SearchSourceKind
import com.nuvio.tv.core.server.SearchSourceOutcome
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay
import com.nuvio.tv.ui.theme.NuvioTheme

private sealed interface SourcesDialog {
    data object Link : SourcesDialog
    data object Server : SourcesDialog
    data class Source(val id: String) : SourcesDialog
}

/** Where the user adds the places Neovio looks for a title. It lists none of its own. */
@Composable
fun SearchSourcesScreen(
    onOpenAddons: () -> Unit,
    onBackPress: () -> Unit,
    viewModel: SearchSourcesViewModel = hiltViewModel()
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val phone by viewModel.phone.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<SourcesDialog?>(null) }
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    fun toast(outcome: SearchSourceOutcome) = Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()

    BackHandler(onBack = onBackPress)
    LaunchedEffect(phone == null) { if (phone == null) runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        SettingsStandaloneScaffold(
            title = stringResource(R.string.search_sources_title),
            subtitle = stringResource(R.string.search_sources_subtitle)
        ) {
            SettingsDetailHeader(
                title = stringResource(R.string.search_sources_title),
                subtitle = stringResource(R.string.search_sources_subtitle)
            )
            SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val state = rememberLazyListState()
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "phone") {
                            SettingsActionRow(
                                title = stringResource(R.string.search_sources_phone),
                                subtitle = stringResource(R.string.search_sources_phone_desc),
                                onClick = viewModel::startPhoneSetup,
                                modifier = Modifier.focusRequester(first)
                            )
                        }
                        item(key = "link") {
                            SettingsActionRow(
                                title = stringResource(R.string.search_sources_paste),
                                subtitle = stringResource(R.string.search_sources_paste_desc),
                                onClick = { dialog = SourcesDialog.Link }
                            )
                        }
                        item(key = "server") {
                            SettingsActionRow(
                                title = stringResource(R.string.search_sources_server),
                                subtitle = stringResource(R.string.search_sources_server_desc),
                                onClick = { dialog = SourcesDialog.Server }
                            )
                        }
                        item(key = "addons") {
                            SettingsActionRow(
                                title = stringResource(R.string.search_sources_addons),
                                subtitle = stringResource(R.string.search_sources_addons_desc),
                                onClick = onOpenAddons
                            )
                        }
                        item(key = "added") { SettingsSectionLabel(text = stringResource(R.string.search_sources_added)) }
                        val sources = rows.orEmpty()
                        if (rows != null && sources.isEmpty()) item(key = "empty") {
                            Text(
                                text = stringResource(R.string.search_sources_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NuvioTheme.colors.TextTertiary
                            )
                        }
                        items(sources, key = { it.source.id }) { row ->
                            SettingsActionRow(
                                title = row.source.name,
                                subtitle = row.host,
                                value = stringResource(if (row.source.enabled) R.string.search_sources_on else R.string.search_sources_off),
                                onClick = { dialog = SourcesDialog.Source(row.source.id) }
                            )
                        }
                    }
                    SettingsVerticalScrollIndicators(state = state)
                }
            }
        }
        phone?.let { setup ->
            QrCodeOverlay(
                qrBitmap = setup.qrCode,
                serverUrl = setup.url,
                instruction = stringResource(R.string.search_sources_qr_instruction),
                onClose = viewModel::stopPhoneSetup,
                status = setup.status
            )
        }
    }

    when (val open = dialog) {
        SourcesDialog.Link -> LinkDialog(busy, onDismiss = { dialog = null }) { link, failed ->
            viewModel.import(link) { outcome -> if (outcome.ok) { toast(outcome); dialog = null } else failed(outcome.message) }
        }
        SourcesDialog.Server -> ServerDialog(busy, onDismiss = { dialog = null }) { kind, url, key, failed ->
            viewModel.addServer(kind, url, key) { outcome -> if (outcome.ok) { toast(outcome); dialog = null } else failed(outcome.message) }
        }
        is SourcesDialog.Source -> rows.orEmpty().firstOrNull { it.source.id == open.id }?.let { row ->
            SourceDialog(row, busy,
                onToggle = { viewModel.setEnabled(row.source.id, !row.source.enabled) },
                onTest = { done -> viewModel.test(row.source) { done(it.message) } },
                onRemove = { dialog = null; viewModel.remove(row.source.id) },
                onDismiss = { dialog = null })
        }
        null -> Unit
    }
}

@Composable
private fun LinkDialog(busy: Boolean, onDismiss: () -> Unit, onImport: (String, (String) -> Unit) -> Unit) {
    var link by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.search_sources_paste),
        subtitle = stringResource(R.string.search_sources_paste_desc)) {
        SourceField(stringResource(R.string.search_sources_link), link, { link = it; message = null })
        DialogMessage(busy, message)
        SettingsDialogActionRow {
            SettingsDialogActionButton(stringResource(R.string.action_cancel), onDismiss)
            SettingsDialogActionButton(stringResource(R.string.search_sources_import), { onImport(link) { message = it } },
                primary = true, enabled = !busy && link.isNotBlank())
        }
    }
}

@Composable
private fun ServerDialog(busy: Boolean, onDismiss: () -> Unit,
    onAdd: (SearchSourceKind, String, String, (String) -> Unit) -> Unit) {
    var kind by remember { mutableStateOf(SearchSourceKind.JACKETT) }
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.search_sources_server),
        subtitle = stringResource(R.string.search_sources_server_desc)) {
        SettingsActionRow(
            title = stringResource(R.string.search_sources_server_type), subtitle = null,
            value = if (kind == SearchSourceKind.JACKETT) "Jackett" else "Prowlarr",
            onClick = { kind = if (kind == SearchSourceKind.JACKETT) SearchSourceKind.PROWLARR else SearchSourceKind.JACKETT }
        )
        SourceField(stringResource(R.string.search_sources_address), url, { url = it; message = null })
        SourceField(stringResource(R.string.search_sources_key), key, { key = it; message = null }, secret = true)
        DialogMessage(busy, message)
        SettingsDialogActionRow {
            SettingsDialogActionButton(stringResource(R.string.action_cancel), onDismiss)
            SettingsDialogActionButton(stringResource(R.string.search_sources_add), { onAdd(kind, url, key) { message = it } },
                primary = true, enabled = !busy && url.isNotBlank() && key.isNotBlank())
        }
    }
}

@Composable
private fun SourceDialog(row: SearchSourceRow, busy: Boolean, onToggle: () -> Unit, onTest: ((String) -> Unit) -> Unit,
    onRemove: () -> Unit, onDismiss: () -> Unit) {
    var message by remember { mutableStateOf<String?>(null) }
    NuvioDialog(onDismiss = onDismiss, title = row.source.name, subtitle = row.host) {
        SettingsToggleRow(title = stringResource(R.string.search_sources_use), subtitle = null, checked = row.source.enabled, onToggle = onToggle)
        DialogMessage(busy, message)
        SettingsDialogActionRow {
            SettingsDialogActionButton(stringResource(R.string.web_btn_remove), onRemove, enabled = !busy)
            SettingsDialogActionButton(stringResource(R.string.search_sources_test), { message = null; onTest { message = it } },
                primary = true, enabled = !busy)
        }
    }
}

@Composable
private fun DialogMessage(busy: Boolean, message: String?) {
    val text = if (busy) stringResource(R.string.search_sources_working) else message ?: return
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
}
