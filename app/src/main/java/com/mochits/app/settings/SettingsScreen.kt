package com.mochits.app.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.mochits.app.R
import com.mochits.app.font.FontItem
import com.mochits.app.home.HomeViewModel
import com.mochits.app.imaging.LaMaDownloadErrorInfo
import com.mochits.app.imaging.LaMaModelManager
import com.mochits.app.imaging.LaMaModelStatus
import com.mochits.app.model.TextStylePreset
import com.mochits.app.script.ScriptFileReader
import com.mochits.app.script.ScriptMappingRepository
import com.mochits.app.script.ScriptSymbolEntry
import com.mochits.app.script.ScriptTestSummary
import com.mochits.app.ui.theme.AppThemeMode
import com.mochits.app.ui.theme.Dimens
import com.mochits.app.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val NO_PAGE = -1

private enum class SettingsPage(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val icon: ImageVector
) {
    APPEARANCE(
        R.string.settings_section_appearance,
        R.string.settings_section_appearance_desc,
        Icons.Default.Palette
    ),
    MODEL(
        R.string.settings_section_model,
        R.string.settings_section_model_desc,
        Icons.Default.CloudDownload
    ),
    PRESETS(
        R.string.settings_section_presets,
        R.string.settings_section_presets_desc,
        Icons.Default.Style
    ),
    FONT(
        R.string.settings_section_font,
        R.string.settings_section_font_desc,
        Icons.Default.TextFields
    ),
    FOLDER(
        R.string.settings_section_folder,
        R.string.settings_section_folder_desc,
        Icons.Default.Folder
    ),
    SCRIPT(
        R.string.settings_section_script,
        R.string.settings_section_script_desc,
        Icons.Default.Description
    ),
    EDITOR(
        R.string.settings_section_editor,
        R.string.settings_section_editor_desc,
        Icons.Default.Edit
    )
}

private val settingsPages = SettingsPage.values()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: HomeViewModel,
    lamaModelManager: LaMaModelManager
) {
    val context = LocalContext.current
    val currentTheme by viewModel.themeMode.collectAsState()
    var selectedPageIndex by rememberSaveable { mutableIntStateOf(NO_PAGE) }
    val currentPage = settingsPages.getOrNull(selectedPageIndex)
    val editorSettingsRepo = remember {
        EditorSettingsRepository(context)
    }
    val settingsScope = rememberCoroutineScope()
    var scriptTestSummary by remember { mutableStateOf<ScriptTestSummary?>(null) }
    var showScriptTest by remember { mutableStateOf(false) }
    val scriptTestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val summary = withContext(Dispatchers.IO) {
                    val repo = ScriptMappingRepository(context).also { it.reload() }
                    ScriptTestSummary.build(context, uri, repo.getMappings(), repo.getSeparator())
                }
                if (summary == null) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_script_test_read_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    scriptTestSummary = summary
                    showScriptTest = true
                }
            }
        }
    }

    BackHandler(enabled = currentPage != null) {
        selectedPageIndex = NO_PAGE
    }

    val screenTitle = if (currentPage != null) {
        stringResource(currentPage.titleRes)
    } else {
        stringResource(R.string.settings_title)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = screenTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (currentPage != null) {
                                selectedPageIndex = NO_PAGE
                            } else {
                                onNavigateBack()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = Dimens.contentMaxWidth)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                when (currentPage) {
                    null -> SettingsMenu(onOpenPage = { selectedPageIndex = it })
                    SettingsPage.APPEARANCE -> AppearancePage(
                        currentTheme = currentTheme,
                        onThemeSelected = { viewModel.setThemeMode(it) }
                    )
                    SettingsPage.MODEL -> ModelPage(lamaModelManager = lamaModelManager)
                    SettingsPage.PRESETS -> PresetPage()
                    SettingsPage.FONT -> FontPage(viewModel = viewModel)
                    SettingsPage.FOLDER -> FolderPage(viewModel = viewModel)
                    SettingsPage.SCRIPT -> ScriptPage(
                        onTestScript = {
                            scriptTestLauncher.launch(
                                arrayOf(ScriptFileReader.TXT_MIME, ScriptFileReader.DOCX_MIME)
                            )
                        }
                    )
                    SettingsPage.EDITOR -> EditorPage(editorSettingsRepo = editorSettingsRepo)
                }
            }
        }
    }

    val testSummary = scriptTestSummary
    if (showScriptTest && testSummary != null) {
        AlertDialog(
            onDismissRequest = { showScriptTest = false },
            title = { Text(stringResource(R.string.settings_script_test_result_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = testSummary.fileName ?: stringResource(R.string.settings_file_fallback),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_script_test_summary,
                            testSummary.pages,
                            testSummary.entries,
                            testSummary.linkedEntries
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (testSummary.symbolCounts.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.settings_script_test_symbols,
                                testSummary.symbolCounts.joinToString(", ") {
                                    context.getString(
                                        R.string.settings_script_test_symbol_item,
                                        it.first,
                                        it.second
                                    )
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    testSummary.warnings.forEach { warning ->
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showScriptTest = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun SettingsMenu(onOpenPage: (Int) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
            settingsPages.forEachIndexed { index, page ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onOpenPage(index) }
                        .heightIn(min = Dimens.touchTarget)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    Icon(
                        imageVector = page.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(page.titleRes),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(page.descriptionRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearancePage(
    currentTheme: AppThemeMode,
    onThemeSelected: (AppThemeMode) -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsSectionTitle(text = stringResource(R.string.settings_theme_title))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
                ThemeOptionRow(
                    label = stringResource(R.string.settings_theme_system),
                    description = stringResource(R.string.settings_theme_system_desc),
                    selected = currentTheme == AppThemeMode.SYSTEM,
                    onClick = { onThemeSelected(AppThemeMode.SYSTEM) }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Spacing.md),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                ThemeOptionRow(
                    label = stringResource(R.string.settings_theme_light),
                    description = stringResource(R.string.settings_theme_light_desc),
                    selected = currentTheme == AppThemeMode.LIGHT,
                    onClick = { onThemeSelected(AppThemeMode.LIGHT) }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Spacing.md),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                ThemeOptionRow(
                    label = stringResource(R.string.settings_theme_dark),
                    description = stringResource(R.string.settings_theme_dark_desc),
                    selected = currentTheme == AppThemeMode.DARK,
                    onClick = { onThemeSelected(AppThemeMode.DARK) }
                )
            }
        }
        SettingsSectionTitle(text = stringResource(R.string.settings_help_title))
        Text(
            text = stringResource(R.string.settings_help_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CompactButton(
            text = stringResource(R.string.settings_open_guide),
            onClick = { openDocs(context) },
            minHeight = Dimens.buttonCompact36,
            filled = false,
            icon = Icons.Default.Info
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_about_version),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.settings_about_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeOptionRow(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .heightIn(min = Dimens.touchTarget)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null
        )
        Spacer(modifier = Modifier.width(Spacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModelPage(lamaModelManager: LaMaModelManager) {
    val context = LocalContext.current
    val modelStatus by lamaModelManager.modelStatus.collectAsState()
    val downloadProgress by lamaModelManager.downloadProgress.collectAsState()
    val lastDownloadError by lamaModelManager.lastDownloadError.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    var showErrorDialog by remember { mutableStateOf(false) }
    val downloadError = lastDownloadError
    val readyToast = stringResource(R.string.settings_lama_ready)

    if (showErrorDialog && downloadError != null) {
        DownloadErrorDialog(
            context = context,
            formattedDetail = downloadError.toFormattedString(),
            errorInfo = downloadError,
            onDismiss = { showErrorDialog = false }
        )
    }

    val startDownload: () -> Unit = {
        coroutineScope.launch {
            val success = lamaModelManager.downloadModel()
            if (success) {
                Toast.makeText(context, readyToast, Toast.LENGTH_SHORT).show()
            } else {
                showErrorDialog = true
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_model_telea),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.settings_model_telea_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Text(
                        text = stringResource(R.string.settings_status_ready),
                        modifier = Modifier.padding(Spacing.xs)
                    )
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_model_lama),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val statusText = when (modelStatus) {
                            LaMaModelStatus.DOWNLOADED -> stringResource(R.string.settings_lama_status_downloaded)
                            LaMaModelStatus.DOWNLOADING -> stringResource(
                                R.string.settings_lama_status_downloading,
                                (downloadProgress * 100).toInt()
                            )
                            LaMaModelStatus.CORRUPTED_ERROR -> stringResource(R.string.settings_lama_status_corrupted)
                            LaMaModelStatus.NOT_DOWNLOADED -> stringResource(R.string.settings_lama_status_not_downloaded)
                        }
                        val statusColor = if (modelStatus == LaMaModelStatus.CORRUPTED_ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor
                        )
                    }

                    when (modelStatus) {
                        LaMaModelStatus.DOWNLOADED -> {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_status_ready),
                                    modifier = Modifier.padding(Spacing.xs)
                                )
                            }
                        }
                        LaMaModelStatus.DOWNLOADING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(Dimens.progressIndicatorSize)
                            )
                        }
                        LaMaModelStatus.CORRUPTED_ERROR -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (downloadError != null) {
                                    IconButton(onClick = { showErrorDialog = true }) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = stringResource(R.string.settings_error_detail_desc),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                CompactButton(
                                    text = stringResource(R.string.settings_retry_download),
                                    onClick = startDownload,
                                    minHeight = Dimens.buttonCompact32,
                                    filled = true,
                                    isError = true,
                                    icon = Icons.Default.Refresh
                                )
                            }
                        }
                        LaMaModelStatus.NOT_DOWNLOADED -> {
                            CompactButton(
                                text = stringResource(R.string.settings_download),
                                onClick = startDownload,
                                minHeight = Dimens.buttonCompact32,
                                filled = true,
                                icon = Icons.Default.Download
                            )
                        }
                    }
                }

                if (modelStatus == LaMaModelStatus.DOWNLOADING) {
                    Spacer(modifier = Modifier.height(Spacing.sm))
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Dimens.progressIndicatorHeight)
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetPage() {
    val context = LocalContext.current
    val styleEntryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            StylePresetEntryPoint::class.java
        )
    }
    val styleRepo = remember { styleEntryPoint.stylePresetRepository() }
    val stylePresets by styleRepo.presets.collectAsState()
    val hiddenBuiltIns by styleRepo.hiddenBuiltInIds.collectAsState()
    val pinnedIds by styleRepo.pinnedPresetIds.collectAsState()
    val styleScope = rememberCoroutineScope()
    var isImportingPresets by remember { mutableStateOf(false) }
    var presetToDelete by remember { mutableStateOf<TextStylePreset?>(null) }

    val importPresetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            isImportingPresets = true
            styleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.bufferedReader().readText()
                        } ?: throw IllegalArgumentException(
                            context.getString(R.string.settings_preset_file_unreadable)
                        )
                    }.mapCatching { json -> styleRepo.importPresetsJson(json) }
                }
                isImportingPresets = false
                result
                    .onSuccess { count ->
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_preset_imported, count),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { e ->
                        Toast.makeText(
                            context,
                            e.message ?: context.getString(R.string.settings_preset_import_failed),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }
    }
    val exportPresetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            styleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(styleRepo.exportCustomsJson().toByteArray())
                        } ?: throw IllegalStateException(
                            context.getString(R.string.settings_preset_export_unwritable)
                        )
                    }.isSuccess
                }
                Toast.makeText(
                    context,
                    context.getString(
                        if (ok) R.string.settings_preset_exported else R.string.settings_preset_export_failed
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            CompactButton(
                text = if (isImportingPresets) {
                    stringResource(R.string.settings_importing)
                } else {
                    stringResource(R.string.settings_import)
                },
                onClick = { importPresetPicker.launch("application/json") },
                minHeight = Dimens.buttonCompact36,
                enabled = !isImportingPresets,
                filled = false,
                icon = Icons.Default.FileDownload,
                loading = isImportingPresets
            )
            CompactButton(
                text = stringResource(R.string.settings_export),
                onClick = { exportPresetPicker.launch("mochits-style-presets.json") },
                minHeight = Dimens.buttonCompact36,
                enabled = stylePresets.any { !it.isBuiltIn },
                filled = true,
                icon = Icons.Default.FileUpload
            )
        }
        SettingsSectionTitle(
            text = stringResource(R.string.settings_presets_all, stylePresets.size)
        )
        if (stylePresets.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_presets_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
                    stylePresets.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = Spacing.xxs),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (preset.isBuiltIn) {
                                        stringResource(
                                            R.string.settings_preset_subtitle,
                                            preset.fontName,
                                            preset.fontStyle
                                        )
                                    } else {
                                        stringResource(
                                            R.string.settings_preset_subtitle_custom,
                                            preset.fontName,
                                            preset.fontStyle,
                                            preset.alignment,
                                            preset.shape
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (preset.isBuiltIn) {
                                Text(
                                    text = stringResource(R.string.settings_preset_builtin),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = Spacing.xs)
                                )
                            }
                            val isPinned = pinnedIds.contains(preset.id)
                            IconButton(
                                onClick = {
                                    styleRepo.setPresetPinned(preset.id, !isPinned)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = stringResource(
                                        if (isPinned) {
                                            R.string.settings_preset_unpin_desc
                                        } else {
                                            R.string.settings_preset_pin_desc
                                        },
                                        preset.name
                                    ),
                                    tint = if (isPinned) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(
                                onClick = { presetToDelete = preset }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(
                                        R.string.settings_preset_delete_desc,
                                        preset.name
                                    ),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
        if (hiddenBuiltIns.isNotEmpty()) {
            CompactButton(
                text = stringResource(R.string.settings_restore_builtin, hiddenBuiltIns.size),
                onClick = {
                    styleRepo.restoreAllBuiltIns()
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_builtin_restored),
                        Toast.LENGTH_SHORT
                    ).show()
                },
                minHeight = Dimens.buttonCompact36,
                filled = false,
                icon = Icons.Default.Refresh
            )
        }
    }

    val doomedPreset = presetToDelete
    if (doomedPreset != null) {
        AlertDialog(
            onDismissRequest = { presetToDelete = null },
            title = { Text(stringResource(R.string.settings_delete_preset_title)) },
            text = {
                Text(
                    text = if (doomedPreset.isBuiltIn) {
                        stringResource(R.string.settings_hide_builtin_message, doomedPreset.name)
                    } else {
                        stringResource(R.string.settings_delete_preset_message, doomedPreset.name)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        styleRepo.deletePreset(doomedPreset.id)
                        presetToDelete = null
                        Toast.makeText(
                            context,
                            context.getString(
                                if (doomedPreset.isBuiltIn) {
                                    R.string.settings_preset_hidden
                                } else {
                                    R.string.settings_preset_deleted
                                },
                                doomedPreset.name
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { presetToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun FontPage(viewModel: HomeViewModel) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val customFonts by viewModel.customFonts.collectAsState()
    var isImporting by remember { mutableStateOf(false) }
    var fontError by remember { mutableStateOf<String?>(null) }
    var fontToDelete by remember { mutableStateOf<FontItem?>(null) }
    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            isImporting = true
            fontError = null
            coroutineScope.launch {
                val name = queryDisplayName(context, uri)
                val result = viewModel.importCustomFont(uri, name)
                isImporting = false
                result
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_font_added, it.name),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { e ->
                        fontError = e.message ?: context.getString(R.string.settings_font_import_failed)
                    }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            CompactButton(
                text = if (isImporting) {
                    stringResource(R.string.settings_importing)
                } else {
                    stringResource(R.string.settings_add_font)
                },
                onClick = { fontPicker.launch("*/*") },
                minHeight = Dimens.buttonCompact40,
                enabled = !isImporting,
                filled = true,
                icon = Icons.Default.FontDownload,
                loading = isImporting
            )
        }
        fontError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        SettingsSectionTitle(
            text = stringResource(R.string.settings_custom_fonts_count, customFonts.size)
        )
        if (customFonts.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_custom_fonts_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
                    customFonts.forEach { font ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = Spacing.xxs),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = font.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { fontToDelete = font }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(
                                        R.string.settings_font_delete_desc,
                                        font.name
                                    ),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val doomedFont = fontToDelete
    if (doomedFont != null) {
        AlertDialog(
            onDismissRequest = { fontToDelete = null },
            title = { Text(stringResource(R.string.settings_delete_font_title)) },
            text = {
                Text(stringResource(R.string.settings_delete_font_message, doomedFont.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCustomFont(doomedFont)
                        fontToDelete = null
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_font_deleted, doomedFont.name),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { fontToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun FolderPage(viewModel: HomeViewModel) {
    val context = LocalContext.current
    val currentFolderUri by viewModel.defaultExportFolderUri.collectAsState()
    val currentFolderName by viewModel.defaultExportFolderName.collectAsState()
    val isFolderValid = remember(currentFolderUri) {
        viewModel.isFolderValid(currentFolderUri)
    }
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            viewModel.updateExportFolderUri(it)
            Toast.makeText(
                context,
                context.getString(R.string.settings_folder_saved),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(Spacing.lg)) {
                Text(
                    text = stringResource(R.string.settings_active_folder),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(Spacing.xs))
                if (currentFolderUri != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        Icon(
                            imageVector = if (isFolderValid) Icons.Default.Folder else Icons.Default.FolderOff,
                            contentDescription = null,
                            tint = if (isFolderValid) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentFolderName ?: currentFolderUri.toString(),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(
                                    if (isFolderValid) {
                                        R.string.settings_folder_ready
                                    } else {
                                        R.string.settings_folder_permission_lost
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isFolderValid) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_folder_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            CompactButton(
                text = stringResource(
                    if (currentFolderUri != null) {
                        R.string.settings_change_folder
                    } else {
                        R.string.settings_pick_folder
                    }
                ),
                onClick = { folderPicker.launch(null) },
                minHeight = Dimens.buttonCompact40,
                filled = true,
                icon = Icons.Default.FolderOpen
            )
        }
    }
}

@Composable
private fun ScriptPage(onTestScript: () -> Unit) {
    val context = LocalContext.current
    val scriptEntryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            ScriptMappingEntryPoint::class.java
        )
    }
    val scriptRepo = remember { scriptEntryPoint.scriptMappingRepository() }
    val mappings by scriptRepo.mappings.collectAsState()
    val separator by scriptRepo.separator.collectAsState()
    val scriptSettingsEntryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            ScriptSettingsEntryPoint::class.java
        )
    }
    val scriptSettingsRepo = remember { scriptSettingsEntryPoint.scriptSettingsRepository() }
    val autoRestore by scriptSettingsRepo.autoRestore.collectAsState()
    val styleEntryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            StylePresetEntryPoint::class.java
        )
    }
    val scriptStyleRepo = remember { styleEntryPoint.stylePresetRepository() }
    val stylePresets by scriptStyleRepo.presets.collectAsState()
    var newSymbol by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_script_auto_restore),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.settings_script_auto_restore_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoRestore,
                    onCheckedChange = { scriptSettingsRepo.setAutoRestore(it) }
                )
            }
        }
        CompactButton(
            text = stringResource(R.string.settings_script_test),
            onClick = onTestScript,
            minHeight = Dimens.buttonCompact36,
            filled = false
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.settings_script_separator_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.settings_script_separator_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = separator,
                    onValueChange = { scriptRepo.setSeparator(it) },
                    label = { Text(stringResource(R.string.settings_script_separator_label)) },
                    placeholder = { Text(stringResource(R.string.settings_script_separator_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            text = stringResource(R.string.settings_script_style_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.settings_script_style_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        mappings.forEach { entry ->
            ScriptMappingRow(
                entry = entry,
                presets = stylePresets,
                onUpdate = { updated ->
                    scriptRepo.setMappings(
                        mappings.map { if (it.symbol == entry.symbol) updated else it }
                    )
                },
                onDelete = {
                    scriptRepo.setMappings(
                        mappings.filter { it.symbol != entry.symbol }
                    )
                }
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = newSymbol,
                onValueChange = { newSymbol = it },
                label = { Text(stringResource(R.string.settings_script_new_symbol_label)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            CompactButton(
                text = stringResource(R.string.action_add),
                onClick = {
                    if (newSymbol.isNotBlank()) {
                        scriptRepo.setMappings(
                            mappings + ScriptSymbolEntry(newSymbol.trim())
                        )
                        newSymbol = ""
                    }
                },
                minHeight = Dimens.buttonCompact40,
                filled = true
            )
        }
        CompactButton(
            text = stringResource(R.string.settings_script_restore_default),
            onClick = {
                scriptRepo.setMappings(ScriptMappingRepository.defaultMappings())
                scriptRepo.setSeparator(ScriptMappingRepository.DEFAULT_SEPARATOR)
            },
            minHeight = Dimens.buttonCompact36,
            filled = false
        )
    }
}

@Composable
private fun EditorPage(editorSettingsRepo: EditorSettingsRepository) {
    val snapToCenter by editorSettingsRepo.snapToCenter.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_editor_snap_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.settings_editor_snap_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = snapToCenter,
                    onCheckedChange = { editorSettingsRepo.setSnapToCenter(it) }
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

/**
 * Tombol ringkas: tinggi visual mengikuti [minHeight] (32/36/40dp) tanpa bentuk pil,
 * sedangkan area sentuh tetap 48dp lewat minimumInteractiveComponentSize bawaan Surface.
 */
@Composable
private fun CompactButton(
    text: String,
    onClick: () -> Unit,
    minHeight: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true,
    isError: Boolean = false,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    loading: Boolean = false
) {
    val active = enabled || loading
    val containerColor = when {
        !filled -> Color.Transparent
        !active -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        isError -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val contentColor = when {
        !active -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        !filled -> MaterialTheme.colorScheme.onSurface
        isError -> MaterialTheme.colorScheme.onError
        else -> MaterialTheme.colorScheme.onPrimary
    }
    val borderColor = if (active) {
        MaterialTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }
    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.semantics { role = Role.Button },
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
        border = if (filled) null else BorderStroke(Dimens.buttonBorder, borderColor)
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = minHeight)
                .padding(horizontal = Spacing.md, vertical = Spacing.xxs),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(Dimens.iconSmall),
                    strokeWidth = Dimens.progressStroke,
                    color = contentColor
                )
                Spacer(modifier = Modifier.width(Spacing.xs))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(Dimens.iconSmall)
                )
                Spacer(modifier = Modifier.width(Spacing.xs))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(Spacing.xs))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(Dimens.iconSmall)
                )
            }
        }
    }
}

@Composable
fun DownloadErrorDialog(
    context: android.content.Context = androidx.compose.ui.platform.LocalContext.current,
    formattedDetail: String? = null,
    errorInfo: LaMaDownloadErrorInfo,
    onDismiss: () -> Unit
) {
    val detail = formattedDetail ?: errorInfo.toFormattedString()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.settings_download_error_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.settings_download_error_message),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(Spacing.md))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(Spacing.md),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            CompactButton(
                text = stringResource(R.string.settings_copy_error_detail),
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("LaMa Model Download Error", detail)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_error_copied),
                        Toast.LENGTH_SHORT
                    ).show()
                },
                minHeight = Dimens.buttonCompact36,
                filled = true,
                icon = Icons.Default.ContentCopy
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

/** Akses singleton repo preset dari layar Pengaturan (tanpa ViewModel baru). */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface StylePresetEntryPoint {
    fun stylePresetRepository(): com.mochits.app.style.StylePresetRepository
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface ScriptMappingEntryPoint {
    fun scriptMappingRepository(): com.mochits.app.script.ScriptMappingRepository
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface ScriptSettingsEntryPoint {
    fun scriptSettingsRepository(): com.mochits.app.script.ScriptSettingsRepository
}

/** Satu baris pemetaan simbol -> preset + flag sambung + hapus. */
@Composable
private fun ScriptMappingRow(
    entry: ScriptSymbolEntry,
    presets: List<TextStylePreset>,
    onUpdate: (ScriptSymbolEntry) -> Unit,
    onDelete: () -> Unit
) {
    var symText by remember(entry.symbol) { mutableStateOf(entry.symbol) }
    var menuOpen by remember { mutableStateOf(false) }
    val currentPreset = presets.find { it.id == entry.presetId }
    val noPresetLabel = stringResource(R.string.settings_script_no_preset)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = symText,
                    onValueChange = {
                        symText = it
                        if (it.isNotBlank()) onUpdate(entry.copy(symbol = it.trim()))
                    },
                    label = { Text(stringResource(R.string.settings_script_symbol_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.9f)
                )
                Box(modifier = Modifier.weight(1.1f)) {
                    CompactButton(
                        text = currentPreset?.name ?: noPresetLabel,
                        onClick = { menuOpen = true },
                        minHeight = Dimens.buttonCompact32,
                        filled = false,
                        trailingIcon = Icons.Default.KeyboardArrowDown
                    )
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(noPresetLabel) },
                            onClick = {
                                menuOpen = false
                                onUpdate(entry.copy(presetId = ""))
                            }
                        )
                        presets.forEach { preset ->
                            val selected = preset.id == entry.presetId
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = preset.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = stringResource(
                                                R.string.settings_preset_selected
                                            )
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    menuOpen = false
                                    onUpdate(entry.copy(presetId = preset.id))
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.settings_script_delete_mapping_desc),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = entry.append,
                    onCheckedChange = {
                        onUpdate(entry.copy(append = it, linked = if (it) false else entry.linked))
                    }
                )
                Text(
                    text = stringResource(R.string.settings_script_append),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = entry.linked,
                    onCheckedChange = {
                        onUpdate(entry.copy(linked = it, append = if (it) false else entry.append))
                    }
                )
                Text(
                    text = stringResource(R.string.settings_script_linked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment
    } catch (_: Exception) {
        uri.lastPathSegment
    }
}

private fun openDocs(context: Context) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://mochits.my.id/"))
        )
    } catch (_: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.settings_open_guide_failed),
            Toast.LENGTH_SHORT
        ).show()
    }
}
