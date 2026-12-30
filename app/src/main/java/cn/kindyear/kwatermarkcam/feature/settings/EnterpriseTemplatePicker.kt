package cn.kindyear.kwatermarkcam.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.core.enterprise.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EnterpriseTemplatePicker(state: EnterpriseState, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val entries =
        remember(state.templates, state.projectId) {
            state.templates.map { t ->
                EnterpriseTemplateEntry(
                    t.getString("id"),
                    t.optString("name"),
                    t.optString("folderId").takeIf { it.isNotBlank() && it != "null" },
                    setOf(state.projectId),
                    sortOrder = t.optInt("sortOrder"),
                )
            }
        }
    val catalog =
        remember(state.templateFolders, entries) {
            EnterpriseTemplateCatalog(state.templateFolders, entries)
        }
    val current = entries.firstOrNull { it.id == state.templateId }
    val currentPath =
        catalog.folderPath(current?.folderId).orEmpty().joinToString(" / ") { it.name }
    Entry(
        Art.lucide_layers,
        current?.name ?: stringResource(R.string.journal_enterprise_unavailable),
        listOf(stringResource(R.string.journal_enterprisetemplatepicker_root), currentPath)
            .filter { it.isNotBlank() }
            .joinToString(" / "),
        click = if (!state.busy && entries.isNotEmpty()) ({ open = true }) else null,
    )
    if (!open) return
    var folderId by remember { mutableStateOf(current?.folderId) }
    var query by remember { mutableStateOf("") }
    // Deleted/moved folders disappear immediately when the authoritative package changes.
    LaunchedEffect(state.templateFolders) {
        if (catalog.folderPath(folderId) == null) folderId = null
    }
    val path = catalog.folderPath(folderId).orEmpty()
    val folders =
        catalog.foldersFor(entries).filter {
            if (query.isBlank()) it.parentId == folderId
            else it.name.contains(query.trim(), ignoreCase = true)
        }
    val templates =
        if (query.isBlank()) entries.filter { it.folderId == folderId }
        else catalog.search(entries, query)
    ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(16.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.journal_enterprisetemplatepicker_title),
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                query,
                { query = it },
                label = { Text(stringResource(R.string.journal_enterprisetemplatepicker_search)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (folderId != null)
                    IconButton(
                        onClick = {
                            folderId = path.lastOrNull()?.parentId
                            query = ""
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.journal_enterprisetemplatepicker_parent),
                        )
                    }
                TextButton(
                    onClick = {
                        folderId = null
                        query = ""
                    }
                ) {
                    Text(stringResource(R.string.journal_enterprisetemplatepicker_root))
                }
                if (path.isNotEmpty())
                    Text(
                        " / " + path.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(folders, key = { "folder:${it.id}" }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.name) },
                        leadingContent = { Icon(Icons.Default.Folder, null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        },
                        modifier =
                            Modifier.clickable {
                                folderId = folder.id
                                query = ""
                            },
                    )
                }
                items(templates, key = { "template:${it.id}" }) { template ->
                    ListItem(
                        headlineContent = { Text(template.name) },
                        supportingContent =
                            if (query.isNotBlank())
                                ({
                                    Text(
                                        catalog
                                            .folderPath(template.folderId)
                                            .orEmpty()
                                            .joinToString(" / ") { it.name }
                                            .ifBlank {
                                                stringResource(
                                                    R.string
                                                        .journal_enterprisetemplatepicker_uncategorized
                                                )
                                            }
                                    )
                                })
                            else null,
                        leadingContent = { Icon(Icons.Default.Layers, null) },
                        trailingContent =
                            if (template.id == state.templateId)
                                ({
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        stringResource(
                                            R.string.journal_enterprisetemplatepicker_current
                                        ),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                })
                            else null,
                        modifier =
                            Modifier.clickable(enabled = !state.busy) {
                                open = false
                                onSelect(template.id)
                            },
                    )
                }
                if (folders.isEmpty() && templates.isEmpty())
                    item {
                        Text(
                            if (query.isBlank())
                                stringResource(
                                    R.string.journal_enterprisetemplatepicker_empty_folder
                                )
                            else
                                stringResource(
                                    R.string.journal_enterprisetemplatepicker_no_matches
                                ),
                            Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }
            Text(
                stringResource(R.string.journal_enterprisetemplatepicker_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
