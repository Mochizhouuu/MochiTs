package com.mochits.app.home
import com.mochits.app.util.Logger

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.mochits.app.R
import com.mochits.app.project.ProjectEntity
import com.mochits.app.project.ProjectFolderEntity
import com.mochits.app.ui.color.ColorUtils
import com.mochits.app.ui.theme.Dimens
import com.mochits.app.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenEditor: (String) -> Unit,
    onOpenProjects: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
    incomingRevision: Int = 0
) {
    val projects by viewModel.projects.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var showFoldersDialog by remember { mutableStateOf(false) }
    var showHomeMenu by remember { mutableStateOf(false) }
    var pendingZip by remember { mutableStateOf<Pair<File, String>?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedProjectIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDelete by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val folderSummaries = remember(folders, projects) {
        buildFolderSummaries(folders, projects)
    }
    val recentProjects = remember(projects) { projects.take(5) }
    val selectedCount = selectedProjectIds.size + selectedFolderIds.size
    val visibleItemCount = folderSummaries.size + recentProjects.size
    val allVisibleSelected = selectedCount == visibleItemCount

    fun leaveSelection() {
        selectionMode = false
        selectedProjectIds = emptySet()
        selectedFolderIds = emptySet()
    }

    fun toggleProject(id: String) {
        selectedProjectIds = if (id in selectedProjectIds) selectedProjectIds - id else selectedProjectIds + id
    }

    fun toggleFolder(id: String) {
        selectedFolderIds = if (id in selectedFolderIds) selectedFolderIds - id else selectedFolderIds + id
    }

    BackHandler(enabled = selectionMode) {
        leaveSelection()
    }

    // File .mts / ZIP dari luar (buka atau bagikan): proses sekali saat tampil.
    LaunchedEffect(incomingRevision) {
        try {
            val prefs = context.getSharedPreferences("mochits_bundle_in", android.content.Context.MODE_PRIVATE)
            val path = prefs.getString("pending_bundle_path", null)
            if (path != null) {
                prefs.edit().remove("pending_bundle_path").apply()
                val id = viewModel.importBundleFile(java.io.File(path))
                if (id != null) {
                    android.widget.Toast.makeText(context, context.getString(R.string.home_bundle_imported), android.widget.Toast.LENGTH_SHORT).show()
                    onOpenEditor(id)
                } else {
                    android.widget.Toast.makeText(context, context.getString(R.string.home_bundle_import_failed), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            val zipPath = prefs.getString("pending_zip_path", null)
            if (zipPath != null) {
                val zipName = prefs.getString("pending_zip_name", null) ?: "Impor.zip"
                prefs.edit()
                    .remove("pending_zip_path")
                    .remove("pending_zip_name")
                    .apply()
                val zipFile = File(zipPath)
                val previous = pendingZip?.first
                if (previous != null && previous.absolutePath != zipFile.absolutePath) {
                    try { previous.delete() } catch (_: Exception) {}
                }
                pendingZip = zipFile to zipName
            }
        } catch (_: Exception) {
        }
    }
    fun toast(msg: String) {
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    val bundleImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                viewModel.isLoading.value = true
                try {
                    val newId = viewModel.importBundleFrom(uri)
                    if (newId != null) {
                        toast(context.getString(R.string.home_bundle_imported))
                        onOpenEditor(newId)
                    } else {
                        toast(context.getString(R.string.home_bundle_import_failed))
                    }
                } finally {
                    viewModel.isLoading.value = false
                }
            }
        }
    }

    fun importPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        coroutineScope.launch {
            viewModel.isLoading.value = true
            try {
                val result = viewModel.importImages(
                    uris = uris,
                    targetFolderId = null,
                    autoFolderName = "Impor ${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}"
                )
                if (result == null || result.projectIds.isEmpty()) {
                    toast(context.getString(R.string.home_images_import_failed))
                } else if (uris.size == 1 && result.folderId == null) {
                    onOpenEditor(result.projectIds.first())
                } else {
                    val folderName = result.folderName
                    val message = if (folderName != null) {
                        context.getString(R.string.home_images_imported_to_folder, result.projectIds.size, folderName)
                    } else {
                        context.getString(R.string.home_images_imported, result.projectIds.size)
                    }
                    toast(message)
                    if (result.failed > 0) {
                        toast(context.getString(R.string.home_images_failed_count, result.failed))
                    }
                }
            } catch (e: Exception) {
                Logger.e("Error: ${e.message}", e)
            } finally {
                viewModel.isLoading.value = false
            }
        }
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(100)
    ) { uris: List<Uri> -> importPickedImages(uris) }

    val fallbackContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> -> importPickedImages(uris) }

    val zipImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                viewModel.isLoading.value = true
                try {
                    val result = viewModel.importZip(uri)
                    when {
                        result == null -> toast(context.getString(R.string.home_zip_import_failed))
                        result.total == 0 -> toast(context.getString(R.string.home_zip_import_empty))
                        else -> {
                            toast(context.getString(R.string.home_zip_imported, result.projects, result.bundles))
                            if (result.failed > 0) {
                                toast(context.getString(R.string.home_zip_entries_failed, result.failed))
                            }
                        }
                    }
                } finally {
                    viewModel.isLoading.value = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.home_selected_count, selectedCount),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { leaveSelection() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.home_cancel_selection)
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                if (allVisibleSelected) {
                                    selectedProjectIds = emptySet()
                                    selectedFolderIds = emptySet()
                                } else {
                                    selectedProjectIds = recentProjects.mapTo(LinkedHashSet()) { it.id }
                                    selectedFolderIds = folderSummaries.mapTo(LinkedHashSet()) { it.folder.id }
                                }
                            }
                        ) {
                            Text(
                                stringResource(
                                    if (allVisibleSelected) R.string.action_cancel else R.string.action_all
                                )
                            )
                        }
                        IconButton(
                            enabled = selectedCount > 0,
                            onClick = { showBulkDelete = true }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.home_delete_selected_desc),
                                tint = if (selectedCount == 0) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                            Text(
                                text = stringResource(R.string.home_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { showHomeMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.home_menu_more_desc),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            DropdownMenu(
                                expanded = showHomeMenu,
                                onDismissRequest = { showHomeMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_menu_import_zip)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showHomeMenu = false
                                        zipImportLauncher.launch(
                                            arrayOf(
                                                "application/zip",
                                                "application/x-zip-compressed",
                                                "application/octet-stream"
                                            )
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_menu_manage_folders)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showHomeMenu = false
                                        showFoldersDialog = true
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_menu_settings)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Settings,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showHomeMenu = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        bottomBar = {
            if (!selectionMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .navigationBarsPadding()
                        .padding(
                            start = Spacing.lg,
                            end = Spacing.lg,
                            top = Spacing.md,
                            bottom = Dimens.bottomBarGap
                        ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        OutlinedButton(
                            onClick = {
                                bundleImportLauncher.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/octet-stream"
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = Dimens.secondaryButtonHeight),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm)
                        ) {
                            Text(
                                text = stringResource(R.string.home_open_project),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                try {
                                    galleryPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                } catch (_: Exception) {
                                    fallbackContentLauncher.launch(arrayOf("image/*"))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = Dimens.secondaryButtonHeight),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm)
                        ) {
                            Text(
                                text = stringResource(R.string.home_import_image),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Button(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Dimens.primaryButtonHeight),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(Dimens.iconMedium)
                        )
                        Spacer(modifier = Modifier.width(Spacing.sm))
                        Text(
                            text = stringResource(R.string.home_create_project),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Spacing.lg)
            ) {
                Spacer(modifier = Modifier.height(Spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_recent_projects),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = onOpenProjects) {
                        Text(stringResource(R.string.home_view_all_projects))
                    }
                }
                Spacer(modifier = Modifier.height(Spacing.xs))

                if (folderSummaries.isEmpty() && recentProjects.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text(
                                text = stringResource(R.string.home_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(Spacing.xs))
                            Text(
                                text = stringResource(R.string.home_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        contentPadding = PaddingValues(
                            top = Spacing.xs,
                            bottom = Spacing.xs,
                            end = Spacing.sm
                        )
                    ) {
                        items(folderSummaries, key = { "folder:${it.folder.id}" }) { summary ->
                            FolderCard(
                                summary = summary,
                                modifier = Modifier.size(Dimens.homeCard),
                                selected = summary.folder.id in selectedFolderIds,
                                selectionMode = selectionMode,
                                onClick = {
                                    if (selectionMode) toggleFolder(summary.folder.id)
                                    else onOpenFolder(summary.folder.id)
                                },
                                onLongClick = {
                                    if (!selectionMode) {
                                        selectionMode = true
                                        selectedFolderIds = setOf(summary.folder.id)
                                    } else {
                                        toggleFolder(summary.folder.id)
                                    }
                                }
                            )
                        }
                        items(recentProjects, key = { "project:${it.id}" }) { project ->
                            RecentProjectCard(
                                project = project,
                                selected = project.id in selectedProjectIds,
                                selectionMode = selectionMode,
                                onClick = {
                                    if (selectionMode) toggleProject(project.id)
                                    else onOpenEditor(project.id)
                                },
                                onLongClick = {
                                    if (!selectionMode) {
                                        selectionMode = true
                                        selectedProjectIds = setOf(project.id)
                                    } else {
                                        toggleProject(project.id)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(Spacing.xl),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.lg)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.home_loading_import),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateProjectDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { title, width, height, isTransparent, backgroundColor ->
                showCreateDialog = false
                coroutineScope.launch {
                    try {
                        val newId = viewModel.createProject(
                            title = title,
                            width = width,
                            height = height,
                            imageUri = null,
                            isTransparent = isTransparent,
                            backgroundColor = backgroundColor,
                            folderId = null
                        )
                        if (newId.isNotBlank()) {
                            onOpenEditor(newId)
                        }
                    } catch (e: Exception) {
                        Logger.e("Error: ${e.message}", e)
                    }
                }
            }
        )
    }

    if (showBulkDelete && selectedCount > 0) {
        AlertDialog(
            onDismissRequest = { showBulkDelete = false },
            title = { Text(stringResource(R.string.home_bulk_delete_title)) },
            text = {
                val projectCount = selectedProjectIds.size
                val folderCount = selectedFolderIds.size
                Text(
                    when {
                        projectCount > 0 && folderCount > 0 -> stringResource(
                            R.string.home_bulk_delete_projects_and_folders,
                            projectCount,
                            folderCount
                        )
                        folderCount > 0 -> stringResource(
                            R.string.home_bulk_delete_folders,
                            folderCount
                        )
                        else -> stringResource(
                            R.string.home_bulk_delete_projects,
                            projectCount
                        )
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val projectIds = selectedProjectIds
                        val folderIds = selectedFolderIds
                        viewModel.deleteProjects(projectIds)
                        viewModel.deleteFolders(folderIds)
                        toast(context.getString(R.string.home_items_deleted, projectIds.size + folderIds.size))
                        showBulkDelete = false
                        leaveSelection()
                    },
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            shape = MaterialTheme.shapes.extraLarge
        )
    }

    if (showFoldersDialog) {
        FoldersDialog(
            folders = folders,
            projects = projects,
            onDismiss = { showFoldersDialog = false },
            onCreate = { name -> viewModel.createFolder(name) },
            onRename = { id, name -> viewModel.renameFolder(id, name) },
            onDelete = { id -> viewModel.deleteFolder(id) }
        )
    }

    pendingZip?.let { (file, name) ->
        AlertDialog(
            onDismissRequest = {
                try { file.delete() } catch (_: Exception) {}
                pendingZip = null
            },
            title = { Text(stringResource(R.string.home_zip_confirm_title)) },
            text = {
                Text(stringResource(R.string.home_zip_confirm_message, name))
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingZip = null
                        coroutineScope.launch {
                            viewModel.isLoading.value = true
                            try {
                                val result = viewModel.importZip(Uri.fromFile(file), name)
                                when {
                                    result == null -> toast(context.getString(R.string.home_zip_import_failed))
                                    result.total == 0 -> toast(context.getString(R.string.home_zip_import_empty))
                                    else -> {
                                        toast(context.getString(R.string.home_zip_imported, result.projects, result.bundles))
                                        if (result.failed > 0) {
                                            toast(context.getString(R.string.home_zip_entries_failed, result.failed))
                                        }
                                    }
                                }
                            } finally {
                                viewModel.isLoading.value = false
                            }
                        }
                    },
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(stringResource(R.string.home_zip_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    try { file.delete() } catch (_: Exception) {}
                    pendingZip = null
                }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            shape = MaterialTheme.shapes.extraLarge
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentProjectCard(
    project: ProjectEntity,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val shape = MaterialTheme.shapes.large
    val scrim = MaterialTheme.colorScheme.scrim
    Card(
        modifier = Modifier
            .size(Dimens.homeCard)
            .then(
                if (selected) Modifier.border(Dimens.swatchSelectedBorder, MaterialTheme.colorScheme.primary, shape)
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ProjectThumbnail(
                path = project.thumbnailPath,
                contentDescription = project.title,
                modifier = Modifier.fillMaxSize()
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(scrim.copy(alpha = 0.28f))
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, scrim.copy(alpha = 0.82f))
                        )
                    )
                    .padding(
                        start = Spacing.md,
                        end = Spacing.md,
                        top = Spacing.xl,
                        bottom = Spacing.sm
                    )
            ) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    // Always-light label over the dark photo scrim.
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selectionMode) {
                SelectionMark(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Spacing.sm)
                )
            }
        }
    }
}

/**
 * One HSV channel slider for the New Project picker: the track is a full
 * gradient (for example the hue rainbow) so the result is readable while
 * dragging, with the label and value above it.
 */
@Composable
private fun HsvSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    gradient: Brush,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = displayValue,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.touchTarget),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Dimens.sliderTrackHeight)
                    .clip(RoundedCornerShape(50))
                    .background(gradient)
                    .border(
                        width = Dimens.swatchBorder,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(50)
                    )
            )
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                colors = SliderDefaults.colors(
                    // White thumb stays visible on any gradient color.
                    thumbColor = Color.White,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    disabledActiveTrackColor = Color.Transparent,
                    disabledInactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, width: Int, height: Int, isTransparent: Boolean, backgroundColor: Int) -> Unit
) {
    val defaultTitle = stringResource(R.string.create_project_default_title)
    val untitledTitle = stringResource(R.string.create_project_untitled)
    var title by rememberSaveable { mutableStateOf(defaultTitle) }
    var widthText by rememberSaveable { mutableStateOf("1080") }
    var heightText by rememberSaveable { mutableStateOf("1920") }
    var isTransparent by rememberSaveable { mutableStateOf(false) }
    var showCustomColor by rememberSaveable { mutableStateOf(false) }

    // HSV picker state drives the sliders, hex field, and quick palette.
    var hsvH by rememberSaveable { mutableStateOf(0f) } // 0..360
    var hsvS by rememberSaveable { mutableStateOf(0f) } // 0..1
    var hsvV by rememberSaveable { mutableStateOf(1f) } // 0..1
    var hexColorInput by rememberSaveable { mutableStateOf("FFFFFF") }

    val selectedColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsvH, hsvS, hsvV)))

    fun syncHexFromHsv() {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hsvH, hsvS, hsvV))
        hexColorInput = String.format("%06X", argb and 0xFFFFFF)
    }

    fun applyColorToHsv(color: Color) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        hsvH = hsv[0]; hsvS = hsv[1]; hsvV = hsv[2]
    }

    fun parseHexColor(input: String): Color? {
        val clean = input.removePrefix("#").trim().uppercase()
        if (clean.length == 6 || clean.length == 8) {
            return try {
                val parsed = clean.toLong(16)
                if (clean.length == 6) Color(parsed or 0xFF000000) else Color(parsed)
            } catch (e: Exception) {
                null
            }
        }
        return null
    }

    val alphaContent = if (isTransparent) 0.38f else 1f
    val hexError = !isTransparent && parseHexColor(hexColorInput) == null
    val ratioPresets = listOf(
        "1:1" to (1920 to 1920),
        "9:16" to (1080 to 1920),
        "16:9" to (1920 to 1080),
        "3:4" to (1440 to 1920)
    )
    val quickPalette = ColorUtils.defaultPresetColors
    val selectColorLabel = stringResource(R.string.create_project_select_color)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.create_project_title),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.create_project_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium
                )

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { widthText = it },
                        label = { Text(stringResource(R.string.create_project_width_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it },
                        label = { Text(stringResource(R.string.create_project_height_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        text = stringResource(R.string.create_project_canvas_ratio),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        ratioPresets.forEach { (ratio, size) ->
                            FilterChip(
                                selected = widthText.toIntOrNull() == size.first &&
                                    heightText.toIntOrNull() == size.second,
                                onClick = {
                                    widthText = size.first.toString()
                                    heightText = size.second.toString()
                                },
                                label = {
                                    Text(
                                        text = ratio,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Dimens.touchTarget)
                        .toggleable(
                            value = isTransparent,
                            role = Role.Checkbox,
                            onValueChange = { isTransparent = it }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isTransparent,
                        onCheckedChange = null
                    )
                    Spacer(modifier = Modifier.width(Spacing.sm))
                    Text(
                        text = stringResource(R.string.create_project_transparent_canvas),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.create_project_background_color),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alphaContent)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(Dimens.colorPreview)
                                .clip(MaterialTheme.shapes.small)
                                .background(
                                    if (isTransparent) MaterialTheme.colorScheme.surfaceVariant
                                    else selectedColor.copy(alpha = alphaContent)
                                )
                                .border(
                                    Dimens.swatchBorder,
                                    MaterialTheme.colorScheme.outline.copy(alpha = alphaContent),
                                    MaterialTheme.shapes.small
                                )
                        )
                        OutlinedTextField(
                            value = hexColorInput,
                            onValueChange = { newHex ->
                                hexColorInput = newHex
                                parseHexColor(newHex)?.let { color ->
                                    applyColorToHsv(color)
                                }
                            },
                            enabled = !isTransparent,
                            label = { Text(stringResource(R.string.create_project_hex_label)) },
                            placeholder = { Text(stringResource(R.string.create_project_hex_placeholder)) },
                            singleLine = true,
                            isError = hexError,
                            supportingText = if (hexError) {
                                { Text(stringResource(R.string.create_project_hex_error)) }
                            } else {
                                null
                            },
                            modifier = Modifier.weight(1f),
                            shape = MaterialTheme.shapes.medium
                        )
                    }

                    if (!isTransparent) {
                        Text(
                            text = stringResource(R.string.create_project_quick_palette),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                        ) {
                            quickPalette.chunked(5).forEach { paletteRow ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                                ) {
                                    paletteRow.forEach { colorInt ->
                                        val swatchColor = Color(colorInt)
                                        val isSelected = selectedColor == swatchColor
                                        val hex = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and colorInt)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = Dimens.touchTarget)
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable(role = Role.Button) {
                                                    applyColorToHsv(swatchColor)
                                                    syncHexFromHsv()
                                                }
                                                .semantics {
                                                    contentDescription = "$selectColorLabel $hex"
                                                    selected = isSelected
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(Dimens.swatchVisual)
                                                    .clip(MaterialTheme.shapes.small)
                                                    .background(swatchColor)
                                                    .border(
                                                        width = if (isSelected) Dimens.swatchSelectedBorder else Dimens.swatchBorder,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                        shape = MaterialTheme.shapes.small
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = if (ColorUtils.isLightColor(colorInt)) Color.Black else Color.White,
                                                        modifier = Modifier.size(Dimens.iconSmall)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Dimens.touchTarget)
                                .toggleable(
                                    value = showCustomColor,
                                    role = Role.Button,
                                    onValueChange = { showCustomColor = it }
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.create_project_custom_color),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = if (showCustomColor) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (showCustomColor) {
                            HsvSliderRow(
                                label = stringResource(R.string.create_project_hue),
                                value = hsvH,
                                valueRange = 0f..360f,
                                displayValue = "${hsvH.toInt()}°",
                                gradient = Brush.horizontalGradient(
                                    listOf(0f, 0.1667f, 0.3333f, 0.5f, 0.6667f, 0.8333f, 1f).map { t ->
                                        Color(android.graphics.Color.HSVToColor(floatArrayOf(t * 360f, 1f, 1f)))
                                    }
                                ),
                                onValueChange = { hsvH = it; syncHexFromHsv() }
                            )
                            HsvSliderRow(
                                label = stringResource(R.string.create_project_saturation),
                                value = hsvS,
                                valueRange = 0f..1f,
                                displayValue = "${(hsvS * 100).toInt()}%",
                                gradient = Brush.horizontalGradient(
                                    listOf(
                                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hsvH, 0f, hsvV))),
                                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hsvH, 1f, hsvV)))
                                    )
                                ),
                                onValueChange = { hsvS = it; syncHexFromHsv() }
                            )
                            HsvSliderRow(
                                label = stringResource(R.string.create_project_brightness),
                                value = hsvV,
                                valueRange = 0f..1f,
                                displayValue = "${(hsvV * 100).toInt()}%",
                                gradient = Brush.horizontalGradient(
                                    listOf(
                                        Color.Black,
                                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hsvH, hsvS, 1f)))
                                    )
                                ),
                                onValueChange = { hsvV = it; syncHexFromHsv() }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = widthText.toIntOrNull() ?: 1080
                    val h = heightText.toIntOrNull() ?: 1920
                    onCreate(
                        title.ifBlank { untitledTitle },
                        w,
                        h,
                        isTransparent,
                        selectedColor.toArgb()
                    )
                },
                shape = MaterialTheme.shapes.medium
            ) {
                Text(stringResource(R.string.create_project_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        shape = MaterialTheme.shapes.extraLarge
    )
}

@Composable
fun FoldersDialog(
    folders: List<ProjectFolderEntity>,
    projects: List<ProjectEntity>,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ProjectFolderEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectFolderEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kelola Folder", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Nama folder baru") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onCreate(newName.trim())
                                newName = ""
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Tambah") }
                }

                if (folders.isEmpty()) {
                    Text(
                        "Belum ada folder. Buat folder untuk mengelompokkan proyek.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(folders, key = { it.id }) { folder ->
                            val count = projects.count { it.folderId == folder.id }
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            folder.name,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "$count proyek",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { renameTarget = folder }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Ganti nama")
                                    }
                                    IconButton(onClick = { deleteTarget = folder }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Hapus folder",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        },
        shape = RoundedCornerShape(20.dp)
    )

    renameTarget?.let { folder ->
        RenameFolderDialog(
            initialName = folder.name,
            onDismiss = { renameTarget = null },
            onRename = { name ->
                onRename(folder.id, name)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Hapus Folder") },
            text = {
                Text(
                    "Hapus folder \"${folder.name}\"? Proyek di dalamnya tidak dihapus, " +
                        "hanya dipindah ke \"Tanpa folder\"."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(folder.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Batal") }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }
}

@Composable
fun RenameFolderDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ganti Nama Folder") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama folder") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onRename(name.trim()) },
                shape = RoundedCornerShape(10.dp)
            ) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
fun MoveProjectDialog(
    project: ProjectEntity?,
    folders: List<ProjectFolderEntity>,
    onDismiss: () -> Unit,
    onMove: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pindahkan ke Folder") },
        text = {
            Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                FolderChoiceRow(
                    label = "Tanpa folder",
                    selected = project?.folderId == null,
                    onClick = { onMove(null) }
                )
                folders.forEach { folder ->
                    FolderChoiceRow(
                        label = folder.name,
                        selected = project?.folderId == folder.id,
                        onClick = { onMove(folder.id) }
                    )
                }
                if (folders.isEmpty()) {
                    Text(
                        "Belum ada folder. Buat folder lewat tombol Kelola.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
private fun FolderChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Dipilih",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
