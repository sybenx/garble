package org.stypox.dicio.gar.settings

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.stypox.dicio.R
import org.stypox.dicio.gar.GarKeepScreenOn
import org.stypox.dicio.gar.apps.AndroidAppLinks
import org.stypox.dicio.gar.apps.AppLinkEntry
import org.stypox.dicio.gar.apps.AppLinkStore
import org.stypox.dicio.gar.apps.LinkContact
import org.stypox.dicio.gar.apps.LinkedApp
import org.stypox.dicio.gar.apps.LinkedApps
import org.stypox.dicio.gar.ui.garble.GarbleSecondaryButton
import org.stypox.dicio.gar.ui.garble.GarbleTextButton
import org.stypox.dicio.gar.ui.garble.LocalGarbleColors
import org.stypox.dicio.settings.ui.SettingsCategoryTitle
import org.stypox.dicio.settings.ui.SettingsItem
import org.stypox.dicio.ui.theme.AppTheme
import javax.inject.Inject

/**
 * The "Linked apps" setting's state: the links in GAR's settings ([AppLinkStore]), whether the
 * phone is locked (as [GarPlacesViewModel.locked]) and the contacts to pick from.
 */
@HiltViewModel
class GarLinkedAppsViewModel @Inject constructor(
    private val application: Application,
    private val dataStore: DataStore<GarSettings>,
) : AndroidViewModel(application) {
    private val links = AndroidAppLinks(application, dataStore)
    private val checks = MutableStateFlow(0)

    val entries: StateFlow<List<AppLinkEntry>?> = dataStore.data
        .map { AppLinkStore.entries(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Whether the phone is locked, read again at every unlock and at [check]; null until read. */
    val locked: StateFlow<Boolean?> = combine(GarKeepScreenOn.unlocks(application), checks) { _, _ ->
        application.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _contacts = MutableStateFlow<List<LinkContact>?>(null)

    /** The contacts to pick from, null until read; empty without contacts access. */
    val contacts: StateFlow<List<LinkContact>?> = _contacts

    /** Reads the lock again, and the contacts' names, which may have changed meanwhile. */
    fun check() {
        checks.value += 1
        viewModelScope.launch(Dispatchers.IO) { links.entries() }
    }

    fun canReadContacts(): Boolean = links.canReadContacts()

    fun loadContacts() {
        viewModelScope.launch(Dispatchers.IO) { _contacts.value = links.contacts() }
    }

    fun save(entry: AppLinkEntry, replacing: AppLinkEntry?) {
        viewModelScope.launch { dataStore.updateData { AppLinkStore.put(it, entry, replacing) } }
    }

    fun remove(entry: AppLinkEntry) {
        viewModelScope.launch { dataStore.updateData { AppLinkStore.remove(it, entry) } }
    }
}

/** Which link the dialog edits: a new one, or [entry]. */
private sealed interface LinkEditing {
    data object New : LinkEditing
    data class Existing(val entry: AppLinkEntry) : LinkEditing
}

/**
 * GAR (gar:apps). "Linked apps": a row per person and app ("Maddy", "Messenger"), and "Add a
 * person". A tap opens [LinkEditorDialog]. Over the lock screen the rows say nothing of the
 * people and don't open ([GarYou.canOpen]), as for "Home and work".
 */
@Composable
fun GarLinkedAppsSetting(viewModel: GarLinkedAppsViewModel = hiltViewModel()) {
    val entries by viewModel.entries.collectAsState()
    val locked by viewModel.locked.collectAsState()
    var editingKey by rememberSaveable { mutableStateOf<Int?>(null) } // -1 new, else an index
    LifecycleResumeEffect(null) {
        viewModel.check()
        onPauseOrDispose {}
    }

    GarLinkedAppsRows(entries, locked) { index ->
        if (GarYou.canOpen(locked)) editingKey = index
    }

    LaunchedEffect(locked) {
        if (!GarYou.canOpen(locked)) {
            editingKey = null
        }
    }
    val editing = when (val key = editingKey) {
        null -> null
        NEW -> LinkEditing.New
        else -> entries?.getOrNull(key)?.let { LinkEditing.Existing(it) }
    }
    if (editing != null && GarYou.canOpen(locked)) {
        LinkEditorDialog(viewModel, editing, onDismiss = { editingKey = null })
    }
}

private const val NEW = -1

@Composable
private fun GarLinkedAppsRows(
    entries: List<AppLinkEntry>?,
    locked: Boolean?,
    onEdit: (Int) -> Unit,
) {
    Column {
        SettingsCategoryTitle(stringResource(R.string.gar_apps_setting_title))
        val open = GarYou.canOpen(locked)
        if (!open && !entries.isNullOrEmpty()) {
            // the header already says Linked apps: only why the names are hidden
            SettingsItem(
                title = stringResource(R.string.gar_apps_setting_locked),
                icon = Icons.Default.Forum,
            )
            return@Column
        }
        entries.orEmpty().forEachIndexed { index, entry ->
            SettingsItem(
                title = entry.name,
                icon = Icons.Default.Forum,
                description = LinkedApps.byKey(entry.app)?.let { stringResource(it.name) } ?: entry.app,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(enabled = open) { onEdit(index) },
            )
        }
        SettingsItem(
            title = stringResource(R.string.gar_apps_setting_add),
            icon = Icons.Default.Add,
            description = if (entries.isNullOrEmpty()) stringResource(R.string.gar_apps_setting_empty) else null,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(enabled = open) { onEdit(NEW) },
        )
    }
}

/**
 * The editor of one link: the person (a contact, searched, or a typed name without contacts
 * access), the app (shown alone while there is one), and the link or id, checked as typed. Save
 * is the dialog's one accent; Remove, for an existing link, asks once more in the error color.
 */
@Composable
private fun LinkEditorDialog(viewModel: GarLinkedAppsViewModel, editing: LinkEditing, onDismiss: () -> Unit) {
    val existing = (editing as? LinkEditing.Existing)?.entry
    var granted by remember { mutableStateOf(viewModel.canReadContacts()) }
    LifecycleResumeEffect(null) {
        granted = viewModel.canReadContacts()
        onPauseOrDispose {}
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(granted) {
        if (granted) {
            viewModel.loadContacts()
        }
    }
    val contacts by viewModel.contacts.collectAsState()

    var personName by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var personKey by rememberSaveable { mutableStateOf(existing?.lookupKey.orEmpty()) }
    var picking by rememberSaveable { mutableStateOf(existing == null) }
    var query by rememberSaveable { mutableStateOf("") }
    var appKey by rememberSaveable { mutableStateOf(existing?.app ?: LinkedApps.ALL.first().key) }
    var idText by rememberSaveable { mutableStateOf(existing?.id.orEmpty()) }
    var askingRemove by rememberSaveable { mutableStateOf(false) }
    val app = LinkedApps.byKey(appKey) ?: LinkedApps.ALL.first()
    val id = app.normalizeId(idText)
    val canSave = personName.isNotBlank() && id != null

    if (askingRemove && existing != null) {
        AlertDialog(
            onDismissRequest = { askingRemove = false },
            title = { Text(stringResource(R.string.gar_apps_remove_ask, existing.name, stringResource(app.name))) },
            text = { Text(stringResource(R.string.gar_apps_remove_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.remove(existing)
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.gar_apps_remove))
                }
            },
            dismissButton = {
                GarbleTextButton(onClick = { askingRemove = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (existing == null) R.string.gar_apps_dialog_title else R.string.gar_apps_dialog_edit_title))
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.save(AppLinkEntry(app.key, personKey, personName.trim(), id!!), existing)
                    onDismiss()
                },
                enabled = canSave,
            ) {
                Text(stringResource(R.string.gar_apps_save))
            }
        },
        dismissButton = {
            GarbleTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Label(stringResource(R.string.gar_apps_person))
                if (picking && granted) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.gar_apps_search)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val found = contacts.orEmpty().filter { contact ->
                        query.isBlank() || contact.name.contains(query.trim(), ignoreCase = true)
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                        items(found) { contact ->
                            PersonRow(contact.name, selected = contact.lookupKey == personKey) {
                                personName = contact.name
                                personKey = contact.lookupKey
                                picking = false
                            }
                        }
                    }
                } else if (picking) {
                    Text(
                        text = stringResource(R.string.gar_apps_no_access),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    GarbleSecondaryButton(onClick = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) }) {
                        Text(stringResource(R.string.gar_apps_grant))
                    }
                    OutlinedTextField(
                        value = personName,
                        onValueChange = {
                            personName = it
                            personKey = ""
                        },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.gar_apps_name_hint)) },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = personName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        GarbleTextButton(onClick = { picking = true }) {
                            Text(stringResource(R.string.gar_apps_change_person))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Label(stringResource(R.string.gar_apps_app))
                for (option in LinkedApps.ALL) {
                    AppRow(option, selected = option.key == app.key, choosable = LinkedApps.ALL.size > 1) {
                        appKey = option.key
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val showError = idText.isNotBlank() && id == null
                OutlinedTextField(
                    value = idText,
                    onValueChange = { idText = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.gar_apps_id)) },
                    supportingText = {
                        Text(stringResource(if (showError) app.idError else app.idHelp))
                    },
                    isError = showError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (existing != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = { askingRemove = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.gar_apps_remove))
                    }
                }
            }
        },
    )
}

@Composable
private fun Label(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

/** A contact to pick; the current one in bold, in the text color (the accent stays off labels). */
@Composable
private fun PersonRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = name,
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) LocalGarbleColors.current.text else Color.Unspecified,
        fontWeight = if (selected) FontWeight.Bold else null,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .wrapContentHeight(Alignment.CenterVertically)
            .padding(vertical = 10.dp),
    )
}

@Composable
private fun AppRow(app: LinkedApp, selected: Boolean, choosable: Boolean, onClick: () -> Unit) {
    // while it is the only app, it is plain text: no disabled control for TalkBack to read
    val pick = if (choosable) {
        Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .wrapContentHeight(Alignment.CenterVertically)
    } else {
        Modifier
    }
    Text(
        text = stringResource(app.name),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (selected && choosable) FontWeight.Bold else null,
        modifier = Modifier
            .fillMaxWidth()
            .then(pick)
            .padding(vertical = 6.dp),
    )
}

@Preview
@Composable
private fun GarLinkedAppsRowsPreview() {
    AppTheme {
        GarLinkedAppsRows(
            entries = listOf(AppLinkEntry("messenger", "key", "Maddy", "100012345678901")),
            locked = false,
            onEdit = {},
        )
    }
}

@Preview
@Composable
private fun GarLinkedAppsRowsEmptyPreview() {
    AppTheme {
        GarLinkedAppsRows(entries = listOf(), locked = false, onEdit = {})
    }
}
