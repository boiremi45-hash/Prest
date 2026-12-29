package com.example.ui

import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Memory
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import com.example.R
import com.example.data.model.CcPreset
import com.example.data.model.ExportRecord
import com.example.data.repository.PresetRepository
import com.example.domain.chateditor.LunaChatEditorCoordinator
import com.example.domain.enhancer.LunaEnhancerCoordinator
import com.example.domain.video.UiState
import com.example.domain.video.VideoExportManager
import com.example.ui.assistant.LunaFloatingAssistantOverlay
import com.example.ui.chateditor.LunaChatEditorScreen
import com.example.ui.enhancer.EnhancerScreen
import com.example.ui.exports.ExportsScreen
import com.example.ui.home.ChristmasHomeBackground
import com.example.ui.home.CreateProjectDialog
import com.example.ui.home.HomeScreen
import com.example.ui.home.LiquidGlassContainer
import com.example.ui.home.OpeningSplashOverlay
import com.example.ui.library.LibraryScreen
import com.example.ui.settings.LunaSettingsScreen
import com.example.ui.studio.StudioScreen
import com.example.ui.studio.StudioViewModel
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object LibraryRoute

@Serializable
data object EditorRoute

@Serializable
data object ExportsRoute

@Serializable
data object EnhancerRoute

@Serializable
data object ChatEditorRoute

@Serializable
data object SettingsRoute

private data class LunaDestination<T : Any>(
    val route: T,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@OptIn(UnstableApi::class)
@Composable
fun LunaApp() {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val useNavigationRail = configuration.screenWidthDp >= 600 ||
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val viewModel: StudioViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                StudioViewModel(
                    repository = PresetRepository(app),
                    exportManager = VideoExportManager(app),
                )
            }
        },
    )

    val presetsState by viewModel.presetsState.collectAsStateWithLifecycle()
    val exportsState by viewModel.exportsState.collectAsStateWithLifecycle()
    val activePreset by viewModel.activePreset.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val recentProjects by viewModel.recentProjects.collectAsStateWithLifecycle()

    var showCreateProjectDialog by remember { mutableStateOf(false) }

    val enhancerCoordinator = remember(context) { LunaEnhancerCoordinator.getInstance(context) }
    val enhancerBanner by enhancerCoordinator.globalBanner.collectAsStateWithLifecycle()
    val enhancerFeedback by enhancerCoordinator.statusFeedback.collectAsStateWithLifecycle()
    val enhancerSavedProjects by enhancerCoordinator.savedProjects.collectAsStateWithLifecycle()
    val enhancerAppSettings by enhancerCoordinator.appSettings.collectAsStateWithLifecycle()
    LaunchedEffect(context) {
        com.example.domain.video.LunaDynamicEffectRegistry.init(context)
    }
    val ffxRepo = remember(context) { com.example.domain.ffx.FfxRepository.getInstance(context) }
    val ffxPresets by ffxRepo.allPresets.collectAsStateWithLifecycle()
    val editorSnapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val editorSelectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val editorPlayheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val activeEditorClip = remember(editorSnapshot, editorSelectedClipId) {
        editorSnapshot.clips.firstOrNull { it.id == editorSelectedClipId } ?: editorSnapshot.clips.firstOrNull()
    }
    val preRenderProgressState by viewModel.preRenderProgress.collectAsStateWithLifecycle()
    var showFfxImportSheet by remember { mutableStateOf(false) }
    var ffxImportState by remember {
        mutableStateOf<com.example.ui.ffx.FfxImportUiState>(com.example.ui.ffx.FfxImportUiState.Idle)
    }
    var editingFfxPreset by remember { mutableStateOf<com.example.domain.ffx.FfxPreset?>(null) }
    var editingFfxLiveOnClip by remember { mutableStateOf(false) }
    var showOpeningSplash by remember {
        mutableStateOf(enhancerCoordinator.consumeOpeningSplashForThisLaunch())
    }
    var mainContentReady by remember { mutableStateOf(!showOpeningSplash) }
    LaunchedEffect(showOpeningSplash) {
        if (!mainContentReady) {
            withFrameNanos { }
            mainContentReady = true
        }
    }
    val scope = rememberCoroutineScope()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isInHome = currentDestination == null || currentDestination.hasRoute(HomeRoute::class)
    val isInEditor = currentDestination?.hasRoute(EditorRoute::class) == true
    val isInEnhancer = currentDestination?.hasRoute(EnhancerRoute::class) == true
    val isInChatEditor = currentDestination?.hasRoute(ChatEditorRoute::class) == true
    val isInSettings = currentDestination?.hasRoute(SettingsRoute::class) == true
    val showChristmasHomeBg = isInHome && enhancerAppSettings.christmasThemeEnabled

    LaunchedEffect(enhancerFeedback, isInEnhancer) {
        val msg = enhancerFeedback ?: return@LaunchedEffect
        if (!isInEnhancer) {
            snackbarHostState.showSnackbar(msg)
            enhancerCoordinator.clearStatusFeedback()
        }
    }

    fun navigateTop(route: Any) {
        if (route is EditorRoute) {
            navController.navigate(route) {
                popUpTo<HomeRoute> { saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        } else {
            if (isInEditor) {
                viewModel.flushAutosave()
            }
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    val destinations = remember {
        listOf(
            LunaDestination(
                route = HomeRoute,
                labelRes = R.string.nav_home,
                selectedIcon = Icons.Filled.Home,
                unselectedIcon = Icons.Outlined.Home,
                testTag = "nav_home",
            ),
            LunaDestination(
                route = LibraryRoute,
                labelRes = R.string.nav_presets,
                selectedIcon = Icons.Filled.CollectionsBookmark,
                unselectedIcon = Icons.Outlined.CollectionsBookmark,
                testTag = "nav_library",
            ),
            LunaDestination(
                route = EditorRoute,
                labelRes = R.string.nav_projects,
                selectedIcon = Icons.Filled.VideoSettings,
                unselectedIcon = Icons.Outlined.VideoSettings,
                testTag = "nav_studio",
            ),
            LunaDestination(
                route = ExportsRoute,
                labelRes = R.string.nav_exports,
                selectedIcon = Icons.Filled.DownloadDone,
                unselectedIcon = Icons.Outlined.DownloadDone,
                testTag = "nav_exports",
            ),
        )
    }

    var shouldNavigateEditorOnImport by remember { mutableStateOf(false) }
    val xmlCcImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            val goEditor = shouldNavigateEditorOnImport
            shouldNavigateEditorOnImport = false
            if (uris.isNotEmpty()) {
                viewModel.importXmlCcsFromUris(
                    context = context,
                    uris = uris,
                    applyLastToClip = goEditor,
                ) {
                    if (goEditor) navigateTop(EditorRoute)
                }
            }
        },
    )

    val ffxImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) {
                showFfxImportSheet = true
                ffxImportState = com.example.ui.ffx.FfxImportUiState.Reading
                scope.launch {
                    val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            val resolver = context.contentResolver
                            var name = "preset.ffx"
                            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                if (c.moveToFirst()) {
                                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                    if (idx >= 0) name = c.getString(idx) ?: name
                                }
                            }
                            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                            if (name.lowercase(java.util.Locale.US).endsWith(".zip") ||
                                (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
                            ) {
                                com.example.domain.ffx.FfxBinaryParser.parseZipBytes(bytes)
                            } else {
                                com.example.domain.ffx.FfxBinaryParser.parseBytes(bytes, name)
                            }
                        }.getOrElse {
                            com.example.domain.ffx.FfxParseResult.Error(
                                com.example.domain.ffx.FfxBinaryParser.UNREADABLE_MESSAGE
                            )
                        }
                    }
                    ffxImportState = when (result) {
                        is com.example.domain.ffx.FfxParseResult.Success ->
                            com.example.ui.ffx.FfxImportUiState.Parsed(result.preset, result.warnings)
                        is com.example.domain.ffx.FfxParseResult.BatchSuccess -> {
                            result.presets.forEach { ffxRepo.saveImportedPreset(it) }
                            com.example.ui.ffx.FfxImportUiState.Parsed(
                                preset = result.presets.first(),
                                batchCount = result.presets.size,
                                failedNames = result.failedFiles.map { it.first },
                            )
                        }
                        is com.example.domain.ffx.FfxParseResult.Error ->
                            com.example.ui.ffx.FfxImportUiState.Failed(result.message)
                    }
                }
            }
        },
    )

    var pendingCcShare by remember { mutableStateOf<CcPreset?>(null) }
    val xmlCcSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/xml"),
        onResult = { destUri ->
            val preset = pendingCcShare
            pendingCcShare = null
            if (destUri != null && preset != null) {
                viewModel.writeXmlCcToUri(context, preset, destUri)
            }
        },
    )

    var pendingVideoSaveCopy by remember { mutableStateOf<ExportRecord?>(null) }
    val mp4SaveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
        onResult = { destUri ->
            val record = pendingVideoSaveCopy
            pendingVideoSaveCopy = null
            if (destUri != null && record != null) {
                viewModel.copyExportToDestination(context, record.localUriString, destUri)
            }
        },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        if (mainContentReady) {
            if (showChristmasHomeBg) {
                ChristmasHomeBackground(
                    animateVideo = !showOpeningSplash && enhancerAppSettings.shouldPlayAnimatedChristmasVideo(),
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Scaffold(
            containerColor = if (showChristmasHomeBg) Color.Transparent else ObsidianBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                // LUNA floating bottom bar with centered mint '+' button (hidden inside Editor/Enhancer/ChatEditor/Settings so workspace fits cleanly)
                if (!useNavigationRail && !isInEditor && !isInEnhancer && !isInChatEditor && !isInSettings) {
                    LunaBottomBar(
                        destinations = destinations,
                        isSelected = { dest -> currentDestination?.hasRoute(dest.route::class) == true },
                        onNavigate = { dest -> navigateTop(dest.route) },
                        onCenterCreateClick = { showCreateProjectDialog = true },
                        christmasGlass = showChristmasHomeBg,
                        reduceMotion = enhancerAppSettings.reduceMotionEnabled,
                    )
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
            if (useNavigationRail) {
                NavigationRail(containerColor = ObsidianSurface) {
                    destinations.forEach { item ->
                        val selected = currentDestination?.hasRoute(item.route::class) == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTop(item.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = stringResource(item.labelRes),
                                )
                            },
                            label = {
                                Text(stringResource(item.labelRes), style = MaterialTheme.typography.labelSmall)
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = LunaMint,
                                selectedTextColor = LunaMint,
                                indicatorColor = LunaMintContainer,
                            ),
                            modifier = Modifier.testTag(item.testTag),
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                if (enhancerBanner.isActive && !isInEnhancer) {
                    Surface(
                        color = if (enhancerBanner.usedCloudAi) CyberCyan else LunaMint,
                        shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                enhancerBanner.completedProjectId?.let { id ->
                                    enhancerSavedProjects.firstOrNull { it.id == id }?.let { rec ->
                                        enhancerCoordinator.selectProjectAsActive(rec)
                                    }
                                }
                                enhancerCoordinator.dismissGlobalDoneBanner()
                                navController.navigate(EnhancerRoute) {
                                    launchSingleTop = true
                                }
                            }
                            .testTag("global_enhancer_status_pill"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = if (enhancerBanner.usedCloudAi) Icons.Filled.Cloud else Icons.Filled.Memory,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = enhancerBanner.pillText,
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianBackground,
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None },
                    ) {
                        composable<HomeRoute> {
                            val loadedPresets = (presetsState as? UiState.Success)?.data.orEmpty()
                            HomeScreen(
                                presetsState = presetsState,
                                recentProjects = recentProjects,
                                showCreateDialog = showCreateProjectDialog,
                                onDismissCreateDialog = { showCreateProjectDialog = false },
                                onRequestCreateDialog = { showCreateProjectDialog = true },
                                onCreateProject = { title, aspect, res, fps ->
                                    showCreateProjectDialog = false
                                    viewModel.createNewProject(title, aspect, res, fps)
                                    navigateTop(EditorRoute)
                                },
                                onOpenProject = { proj ->
                                    viewModel.openProjectSummary(proj, loadedPresets, context)
                                    navigateTop(EditorRoute)
                                },
                                onDeleteProject = { proj ->
                                    viewModel.deleteProject(proj.id)
                                },
                                onSelectTemplate = { preset ->
                                    viewModel.applyPreset(preset)
                                    navigateTop(EditorRoute)
                                },
                                onNavigateLibrary = { navigateTop(LibraryRoute) },
                                onImportCcClick = {
                                    shouldNavigateEditorOnImport = false
                                    xmlCcImportLauncher.launch(arrayOf("*/*"))
                                },
                                onOpenEnhancer = {
                                    navController.navigate(EnhancerRoute) { launchSingleTop = true }
                                },
                                onOpenSettings = {
                                    navController.navigate(SettingsRoute) { launchSingleTop = true }
                                },
                                christmasThemeEnabled = enhancerAppSettings.christmasThemeEnabled,
                                reduceMotionEnabled = enhancerAppSettings.reduceMotionEnabled,
                            )
                        }

                    composable<EditorRoute> {
                        EditorRouteHost(
                            viewModel = viewModel,
                            presetsState = presetsState,
                            onImportCc = {
                                shouldNavigateEditorOnImport = false
                                xmlCcImportLauncher.launch(arrayOf("*/*"))
                            },
                            onShareCcXml = { cc ->
                                pendingCcShare = cc
                                val cleanBase = cc.fileName.substringBeforeLast('.').ifBlank { "luna_cc" }
                                xmlCcSaveLauncher.launch("$cleanBase.xml")
                            },
                            onSaveCopyAs = { record ->
                                pendingVideoSaveCopy = record
                                mp4SaveCopyLauncher.launch(record.outputFileName)
                            },
                            onNavigateBackHome = {
                                viewModel.flushAutosave()
                                if (!navController.popBackStack<HomeRoute>(inclusive = false)) {
                                    navigateTop(HomeRoute)
                                }
                            },
                            autoPreRenderEnabled = enhancerAppSettings.autoPreRenderEnabled,
                            preRenderAllClipsEnabled = enhancerAppSettings.preRenderAllClipsEnabled,
                            onToggleAutoPreRender = enhancerCoordinator::setAutoPreRenderEnabled,
                            onTogglePreRenderAllClips = enhancerCoordinator::setPreRenderAllClipsEnabled,
                        )
                    }

                    composable<LibraryRoute> {
                        LibraryScreen(
                            presetsState = presetsState,
                            activePresetId = activePreset.id,
                            onImportCcClick = {
                                shouldNavigateEditorOnImport = false
                                xmlCcImportLauncher.launch(arrayOf("*/*"))
                            },
                            onApplyPreset = { preset ->
                                viewModel.applyPreset(preset)
                                navigateTop(EditorRoute)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onRenamePreset = { cc, newName -> viewModel.renameCcPreset(cc, newName) },
                            onDuplicatePreset = { cc -> viewModel.duplicateCcPreset(cc) },
                            onExportXmlFile = { preset ->
                                pendingCcShare = preset
                                val cleanBase = preset.fileName.substringBeforeLast('.').ifBlank { "luna_cc" }
                                xmlCcSaveLauncher.launch("$cleanBase.xml")
                            },
                            onDeletePreset = { viewModel.deletePreset(it) },
                            onSeedStarterPack = { viewModel.seedStarterPackIfEmpty() },
                            ffxPresets = ffxPresets,
                            activeFfxId = activeEditorClip?.ffxPreset?.id,
                            onOpenFfxImport = {
                                ffxImportState = com.example.ui.ffx.FfxImportUiState.Idle
                                showFfxImportSheet = true
                            },
                            onToggleFfxEnabled = { preset ->
                                val toggled = preset.copy(isEnabled = !preset.isEnabled)
                                ffxRepo.updatePreset(toggled)
                                if (activeEditorClip?.ffxPreset?.id == toggled.id) {
                                    viewModel.updateActiveClipFfxPreset(toggled)
                                }
                            },
                            onEditFfxChain = { preset ->
                                editingFfxPreset = preset
                                editingFfxLiveOnClip = (activeEditorClip?.ffxPreset?.id == preset.id)
                            },
                            onApplyFfxSelected = { preset ->
                                viewModel.applyFfxPreset(preset, applyToAllClips = false)
                                editingFfxPreset = preset
                                editingFfxLiveOnClip = true
                                navigateTop(EditorRoute)
                            },
                            onApplyFfxAllClips = { preset ->
                                viewModel.applyFfxPreset(preset, applyToAllClips = true)
                                editingFfxPreset = preset
                                editingFfxLiveOnClip = true
                                navigateTop(EditorRoute)
                            },
                        )
                    }

                    composable<ExportsRoute> {
                        ExportsScreen(
                            exportsState = exportsState,
                            onSaveCopyToFolder = { record ->
                                pendingVideoSaveCopy = record
                                mp4SaveCopyLauncher.launch(record.outputFileName)
                            },
                            onDeleteExportRecord = { viewModel.deleteExportRecord(it) },
                        )
                    }

                    composable<EnhancerRoute> {
                        EnhancerScreen(
                            coordinator = enhancerCoordinator,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTop(HomeRoute)
                                }
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) { launchSingleTop = true }
                            },
                            onSendToTimeline = { enhancedUri ->
                                viewModel.selectVideo(context, enhancedUri)
                                navigateTop(EditorRoute)
                            },
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                        )
                    }

                    composable<ChatEditorRoute> {
                        val chatEditorCoordinator = remember(context) {
                            LunaChatEditorCoordinator.getInstance(context)
                        }
                        LunaChatEditorScreen(
                            coordinator = chatEditorCoordinator,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTop(HomeRoute)
                                }
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) { launchSingleTop = true }
                            },
                            onEditInTimeline = { compiled ->
                                viewModel.loadAiGeneratedSnapshot(
                                    context = context,
                                    title = compiled.suggestedTitle,
                                    generatedSnapshot = compiled.snapshot,
                                )
                                navigateTop(EditorRoute)
                            },
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                        )
                    }

                    composable<SettingsRoute> {
                        LunaSettingsScreen(
                            coordinator = enhancerCoordinator,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTop(HomeRoute)
                                }
                            },
                        )
                    }
                }
            }
            }
        }
        }
        }

        if (!showOpeningSplash && isInEditor && activeEditorClip?.ffxPreset != null) {
            val activeFfx = activeEditorClip.ffxPreset!!
            Surface(
                color = LunaMintContainer,
                shape = RoundedCornerShape(50),
                border = androidx.compose.foundation.BorderStroke(1.dp, LunaMint.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 54.dp, end = 12.dp)
                    .clickable {
                        editingFfxPreset = activeFfx
                        editingFfxLiveOnClip = true
                    }
                    .testTag("editor_ffx_chain_pill"),
            ) {
                Text(
                    text = "FFX: ${activeFfx.type.badge}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LunaMint,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        if (!showOpeningSplash && (isInHome || isInEditor)) {
            LunaFloatingAssistantOverlay(
                viewModel = viewModel,
                bottomClearanceDp = if (isInHome) 92.dp else 96.dp,
                onNavigateEditor = { navigateTop(EditorRoute) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (showOpeningSplash) {
            OpeningSplashOverlay(
                onDontShowAgainChanged = { dontShowAgain ->
                    enhancerCoordinator.setShowOpeningAnimation(!dontShowAgain)
                },
                onFinished = { showOpeningSplash = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (showCreateProjectDialog) {
        CreateProjectDialog(
            defaultTitle = "LUNA Project ${recentProjects.size + 1}",
            onDismiss = { showCreateProjectDialog = false },
            onCreate = { title, aspect, res, fps ->
                showCreateProjectDialog = false
                viewModel.createNewProject(title, aspect, res, fps)
                navigateTop(EditorRoute)
            },
        )
    }

    if (showFfxImportSheet) {
        com.example.ui.ffx.FfxImportSheet(
            state = ffxImportState,
            onPickFileClick = {
                ffxImportLauncher.launch(arrayOf("*/*"))
            },
            onPresetEdited = { updated ->
                val cur = ffxImportState
                if (cur is com.example.ui.ffx.FfxImportUiState.Parsed) {
                    ffxImportState = cur.copy(preset = updated)
                }
            },
            onSaveToMyPack = { preset ->
                ffxRepo.saveImportedPreset(preset)
                viewModel.postStatusMessage("Saved '${preset.name}' to My Pack")
            },
            onApplySelected = { preset ->
                ffxRepo.saveImportedPreset(preset)
                viewModel.applyFfxPreset(preset, applyToAllClips = false)
                showFfxImportSheet = false
                editingFfxPreset = preset
                editingFfxLiveOnClip = true
                navigateTop(EditorRoute)
            },
            onApplyAllClips = { preset ->
                ffxRepo.saveImportedPreset(preset)
                viewModel.applyFfxPreset(preset, applyToAllClips = true)
                showFfxImportSheet = false
                editingFfxPreset = preset
                editingFfxLiveOnClip = true
                navigateTop(EditorRoute)
            },
            onDismiss = { showFfxImportSheet = false },
        )
    }

    editingFfxPreset?.let { sheetPreset ->
        val totalMs = editorSnapshot.clips.sumOf { it.timelineDurationMs() }.coerceAtLeast(1_000L)
        val playNorm = (editorPlayheadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        com.example.ui.ffx.FfxChainEditorSheet(
            preset = sheetPreset,
            playheadNorm = playNorm,
            preRenderProgress = (preRenderProgressState.overallPercent / 100f).coerceIn(0f, 1f),
            isPreRendering = preRenderProgressState.isRendering,
            preRenderDone = preRenderProgressState.isFullyCached(),
            onPresetUpdated = { updated ->
                editingFfxPreset = updated
                ffxRepo.updatePreset(updated)
                if (editingFfxLiveOnClip) {
                    viewModel.updateActiveClipFfxPreset(updated)
                }
            },
            onApplySelected = { updated ->
                viewModel.applyFfxPreset(updated, applyToAllClips = false)
                editingFfxLiveOnClip = true
                editingFfxPreset = null
                navigateTop(EditorRoute)
            },
            onApplyAllClips = { updated ->
                viewModel.applyFfxPreset(updated, applyToAllClips = true)
                editingFfxLiveOnClip = true
                editingFfxPreset = null
                navigateTop(EditorRoute)
            },
            onBeforeAfterHoldChanged = { holding ->
                viewModel.setBypassEffects(holding)
            },
            onPreRenderClick = {
                viewModel.preRenderPreviewCache(context = context, includeAllClips = false, onlySelectedClip = true)
            },
            onDismiss = {
                viewModel.setBypassEffects(false)
                editingFfxPreset = null
            },
        )
    }
}

private class EditorViewModelBindings(viewModel: StudioViewModel) {
    val onSelectClip: (String?) -> Unit = viewModel::selectClip
    val onSelectOverlay: (String?) -> Unit = viewModel::selectOverlay
    val onSelectEffectLayer: (String?) -> Unit = viewModel::selectEffectLayer
    val onSelectText: (String?) -> Unit = viewModel::selectTextTrack
    val onSelectAudio: (String?) -> Unit = viewModel::selectAudioTrack
    val onSelectClipKeyframe: (String, String) -> Unit = viewModel::selectClipKeyframe
    val onSelectTextKeyframe: (String, String) -> Unit = viewModel::selectTextKeyframe
    val onSelectClipVolumeKeyframe: (String, String) -> Unit = viewModel::selectClipVolumeKeyframe
    val onSelectAudioVolumeKeyframe: (String, String) -> Unit = viewModel::selectAudioVolumeKeyframe
    val onClearAllSelections: () -> Unit = viewModel::clearAllTrackSelections
    val onCommitHistory: () -> Unit = viewModel::commitTimelineHistory
    val onUpdatePlayhead: (Long) -> Unit = viewModel::updatePlayhead
    val onUpdateZoom: (Float) -> Unit = viewModel::updateTimelineZoom
    val onUndo: () -> Unit = viewModel::undo
    val onRedo: () -> Unit = viewModel::redo
    val onSplitClip: () -> Unit = viewModel::splitSelectedOrActiveClip
    val onMoveClip: (String, Long) -> Unit = viewModel::moveVideoClip
    val onMoveClipToTrack: (String, Int) -> Unit = viewModel::moveVideoClipToTrack
    val onMoveOverlay: (String, Long) -> Unit = viewModel::moveOverlay
    val onMoveEffect: (String, Long) -> Unit = viewModel::moveEffectLayer
    val onMoveText: (String, Long) -> Unit = viewModel::moveTextTrack
    val onMoveAudio: (String, Long) -> Unit = viewModel::moveAudioTrack
    val onMoveAudioToSlot: (String, Int) -> Unit = viewModel::moveAudioToSlot
    val onTrimClipEdge: (String, Boolean, Long) -> Unit = viewModel::trimClipEdge
    val onTrimOverlayEdge: (String, Boolean, Long) -> Unit = viewModel::trimOverlayEdge
    val onTrimEffectEdge: (String, Boolean, Long) -> Unit = viewModel::trimEffectEdge
    val onTrimTextEdge: (String, Boolean, Long) -> Unit = viewModel::trimTextEdge
    val onTrimAudioEdge: (String, Boolean, Long) -> Unit = viewModel::trimAudioEdge
    val onAddVideoTrack: () -> Unit = viewModel::addVideoTrack
    val onToggleTrackHidden: (String) -> Unit = viewModel::toggleTrackHidden
    val onToggleTrackLocked: (String) -> Unit = viewModel::toggleTrackLocked
    val onToggleTrackMuted: (String) -> Unit = viewModel::toggleTrackMuted
    val onResizeTrackHeight: (String, Float) -> Unit = viewModel::resizeTrackHeight
    val onDuplicateClip: () -> Unit = viewModel::duplicateSelectedClip
    val onDeleteClip: () -> Unit = viewModel::deleteSelectedClip
    val onFreezeClip: () -> Unit = viewModel::freezeSelectedClipAtPlayhead
    val onResetClipAll: () -> Unit = viewModel::resetSelectedClipAll
    val onMoveClipToOverlay: () -> Unit = viewModel::demoteSelectedClipToOverlay
    val onToggleMuteClip: (String) -> Unit = viewModel::toggleMuteClip
    val onToggleBeat: () -> Unit = viewModel::toggleBeatAtPlayhead
    val onUpdateVolume: (Int, Boolean, Boolean) -> Unit = viewModel::updateSelectedClipVolume
    val onAddClipVolumeKeyframe: () -> Unit = viewModel::addOrUpdateClipVolumeKeyframeAtPlayhead
    val onDeleteClipVolumeKeyframe: () -> Unit = viewModel::deleteClipVolumeKeyframeAtPlayhead
    val onDeleteAllClipVolumeKeyframes: () -> Unit = viewModel::deleteAllClipVolumeKeyframes
    val onUpdateSpeed: (com.example.data.model.SpeedSettings) -> Unit = viewModel::updateSelectedClipSpeed
    val onUpdateOpacity: (Float) -> Unit = viewModel::updateSelectedClipOpacity
    val onUpdateTransform: (com.example.data.model.TransformSettings) -> Unit = viewModel::updateSelectedClipTransform
    val onFillCanvas: () -> Unit = viewModel::fillSelectedClipCanvas
    val onResetTransform: () -> Unit = viewModel::resetSelectedClipTransform
    val onApplyPreviewVideoGesture: (Float, Float, Float, Float) -> Unit = viewModel::applyPreviewVideoGesture
    val onUpdateCrop: (com.example.data.model.CropSettings) -> Unit = viewModel::updateSelectedClipCrop
    val onUpdateMask: (com.example.data.model.MaskSettings) -> Unit = viewModel::updateSelectedClipMask
    val onUpdateMotionBlur: (com.example.data.model.MotionBlurSettings) -> Unit = viewModel::updateSelectedClipMotionBlur
    val onUpdateStabilize: (com.example.data.model.StabilizeMode) -> Unit = viewModel::updateSelectedClipStabilize
    val onUpdateAnimation: (com.example.data.model.AnimationSettings) -> Unit = viewModel::updateSelectedClipAnimation
    val onToggleKeyframeMode: () -> Unit = viewModel::toggleKeyframeMode
    val onAddTransformKeyframe: () -> Unit = viewModel::addTransformKeyframeAtPlayhead
    val onAddTransformKeyframeAtEdge: (Boolean) -> Unit = viewModel::addTransformKeyframeAtEdge
    val onDeleteTransformKeyframe: () -> Unit = viewModel::deleteCurrentOrSelectedTransformKeyframe
    val onDeleteAllTransformKeyframes: () -> Unit = viewModel::deleteAllTransformKeyframes
    val onToggleKeyframe: () -> Unit = viewModel::toggleKeyframeAtPlayhead
    val onSetSegmentGraph: (String, com.example.data.model.EasingGraph) -> Unit = viewModel::setKeyframeSegmentGraph
    val onApplyEffect: (com.example.data.model.CapCutEffectType, Float) -> Unit = viewModel::applyOrAddEffect
    val onSplitEffect: (String) -> Unit = viewModel::splitEffectAtPlayhead
    val onDuplicateEffect: (String) -> Unit = viewModel::duplicateEffectLayer
    val onSetEffectObjectTarget: (String, Boolean) -> Unit = viewModel::setEffectObjectTarget
    val onDeleteEffect: (String) -> Unit = viewModel::removeEffectLayer
    val onApplyCapCutTimeslice: () -> Unit = viewModel::applyCapCutTimeslice
    val onApplyNodeTimeslice: () -> Unit = { viewModel.applyNodeTimeslice() }
    val onSetTimesliceFreezeAtPlayhead: () -> Unit = viewModel::setTimesliceFreezeAtPlayhead
    val onUpdateTimeslice: (com.example.data.model.TimesliceSettings, Boolean) -> Unit = viewModel::updateTimesliceSettings
    val onToggleTimeslicePreview: () -> Unit = viewModel::toggleTimeslicePreview
    val onRemoveTimeslice: () -> Unit = viewModel::removeTimeslice
    val onSaveTimeslicePreset: () -> Unit = viewModel::saveTimesliceAsPreset
    val onUpdateTransition: (String, com.example.data.model.TransitionType, Float, Boolean) -> Unit = viewModel::updateTransition
    val onUpdateAdjust: (com.example.data.model.AdjustSettings) -> Unit = viewModel::updateAdjust
    val onAutoAdjust: () -> Unit = viewModel::applySmartAutoAdjust
    val onResetAdjust: () -> Unit = viewModel::resetAdjust
    val onSelectPreset: (CcPreset) -> Unit = viewModel::applyPreset
    val onChangeFilterIntensity: (Float) -> Unit = viewModel::setFilterIntensity
    val onUpdateOverlay: (com.example.data.model.OverlayTrackItem) -> Unit = viewModel::updateOverlay
    val onSplitOverlay: (String) -> Unit = viewModel::splitOverlayAtPlayhead
    val onDuplicateOverlay: (String) -> Unit = viewModel::duplicateOverlay
    val onDeleteOverlay: (String) -> Unit = viewModel::deleteOverlay
    val onAddTextOrCaption: (String, Boolean) -> Unit = viewModel::addTextOrCaption
    val onUpdateTextTrack: (com.example.data.model.TextTrackItem) -> Unit = viewModel::updateTextTrack
    val onUpdateTextTransform: (Float, Float, Float, Float, Float, Boolean) -> Unit = viewModel::updateSelectedTextTransform
    val onSplitText: (String) -> Unit = viewModel::splitTextAtPlayhead
    val onGenerateAutoCaptions: () -> Unit = viewModel::generateAutoCaptions
    val onDeleteText: (String) -> Unit = viewModel::deleteTextTrack
    val onUpdateAudioVolume: (String, Int, Boolean) -> Unit = viewModel::updateAudioVolume
    val onAddAudioVolumeKeyframe: (String) -> Unit = viewModel::addOrUpdateAudioVolumeKeyframeAtPlayhead
    val onDeleteAudioVolumeKeyframe: (String) -> Unit = viewModel::deleteAudioVolumeKeyframeAtPlayhead
    val onDeleteAllAudioVolumeKeyframes: (String) -> Unit = viewModel::deleteAllAudioVolumeKeyframes
    val onSplitAudio: (String) -> Unit = viewModel::splitAudioAtPlayhead
    val onDuplicateAudio: (String) -> Unit = viewModel::duplicateAudioTrack
    val onDeleteAudio: (String) -> Unit = viewModel::deleteAudioTrack
    val onToggleEndingCard: () -> Unit = viewModel::toggleEndingCard
    val onSelectAspect: (com.example.data.model.AspectPreset) -> Unit = viewModel::setAspectPreset
    val onSelectBg: (Long) -> Unit = viewModel::setCanvasBackground
    val onCycleCanvasFit: () -> Unit = viewModel::cycleCanvasFitMode
    val onToggleBypass: () -> Unit = viewModel::toggleBypass
    val onStartExport: (com.example.domain.video.ExportConfig) -> Unit = viewModel::startHighQualityExport
    val onStartTestPreviewExport: (com.example.domain.video.ExportConfig) -> Unit = viewModel::startTestPreviewExport
    val onCancelExport: () -> Unit = viewModel::cancelExport
    val onResetExportState: () -> Unit = viewModel::resetExportState
    val onShowToast: (String) -> Unit = viewModel::postStatusMessage
    val onSwitchEditorLayout: (com.example.data.model.EditorLayoutMode, Float) -> Unit = viewModel::switchEditorLayout
    val onToggleDrawBonesMode: () -> Unit = viewModel::toggleDrawBonesMode
    val onAddBoneAtPreview: (Float, Float) -> Unit = viewModel::addBoneAtPreview
    val onCreateRootBone: () -> Unit = viewModel::createRootBone
    val onCreateChildBone: () -> Unit = viewModel::createChildBone
    val onSelectBone: (String?) -> Unit = viewModel::selectBone
    val onUpdateBone: (com.example.data.model.RigBone, Boolean) -> Unit = viewModel::updateBone
    val onDeleteBone: (String) -> Unit = viewModel::deleteBone
    val onAttachBoneToSelected: (String, String?) -> Unit = viewModel::attachBoneToSelected
    val onPreviewCatalogEffect: (com.example.data.model.CatalogEffectSpec?) -> Unit = viewModel::previewCatalogEffectSpec
    val onAddEffectFromCatalog: (com.example.data.model.CatalogEffectSpec) -> Unit = viewModel::addEffectFromCatalog
    val onApplyOrUpdateCutCatalogEffect: (com.example.data.model.CatalogEffectSpec) -> Unit = viewModel::applyOrUpdateCutCatalogEffect
    val onToggleEffectEnabled: (String) -> Unit = viewModel::toggleEffectEnabled
    val onMoveEffectOrder: (String, Int) -> Unit = viewModel::moveEffectOrder
    val onUpdateEffectParams: (String, Float, Float, Float, Float, Float, Boolean) -> Unit = viewModel::updateEffectParams
    val onResetEffectParams: (String) -> Unit = viewModel::resetEffectParams
    val onToggleEffectFavorite: (String) -> Unit = viewModel::toggleEffectFavorite
    val onSetFitPresetToClip: (Boolean) -> Unit = viewModel::setFitPresetToClip
    val onApplyPresetWithFit: (CcPreset) -> Unit = viewModel::applyPresetWithFit
    val onTogglePresetFavorite: (CcPreset) -> Unit = viewModel::toggleFavorite
    val onSetPresetFolder: (CcPreset, String) -> Unit = viewModel::setPresetFolder
    val onToggleCcEnabled: () -> Unit = viewModel::toggleCcEnabled
    val onUpdateClipCcLive: (CcPreset, Float, Boolean) -> Unit = viewModel::updateSelectedClipCcLive
    val onSaveClipCc: (String, String, Boolean, CcPreset?, Float?) -> Unit = viewModel::saveSelectedClipCc
    val onRemoveClipCc: () -> Unit = viewModel::removeCcFromSelectedClip
    val onRenameCc: (CcPreset, String) -> Unit = viewModel::renameCcPreset
    val onDuplicateCc: (CcPreset) -> Unit = viewModel::duplicateCcPreset
    val onDeleteCc: (String) -> Unit = viewModel::deletePreset
    val onApplyCompositionSettings: (com.example.data.model.AspectPreset, Int, Int, String, Int, Long) -> Unit = viewModel::applyCompositionSettings
    val onFlipSelectedHorizontal: () -> Unit = viewModel::flipSelectedHorizontal
    val onFlipSelectedVertical: () -> Unit = viewModel::flipSelectedVertical
    val onApplyCanvasFitToSelected: (com.example.data.model.CanvasFitMode) -> Unit = viewModel::applyCanvasFitToSelected
    val onToggleClippingMaskSelected: () -> Unit = viewModel::toggleClippingMaskSelected
    val onToggleMagneticSnapping: () -> Unit = viewModel::toggleMagneticSnapping
    val onUpdateSelectedClipProProps: (Boolean, (com.example.data.model.VideoClipSegment) -> com.example.data.model.VideoClipSegment) -> Unit = viewModel::updateSelectedClipProProps
    val onSetPreviewQuality: (com.example.data.model.PreviewQuality) -> Unit = viewModel::setPreviewQuality
    val onCyclePreviewQuality: () -> Unit = viewModel::cyclePreviewQuality
    val onReportPreviewFrameDrop: () -> Unit = viewModel::reportPreviewFrameDrop
    val onRecoverPreviewQuality: () -> Unit = viewModel::recoverPreviewQuality
    val onSelectCcTrack: (String?) -> Unit = viewModel::selectCcTrack
    val onToggleCcTrackEnabled: (String) -> Unit = viewModel::toggleCcTrackEnabled
    val onToggleCcLayerEnabled: (String, String) -> Unit = viewModel::toggleCcLayerEnabled
    val onUpdateCcTrackIntensity: (String, Float, Boolean) -> Unit = viewModel::updateCcTrackIntensity
    val onMoveCcTrack: (String, Long) -> Unit = viewModel::moveCcTrack
    val onTrimCcTrackEdge: (String, Boolean, Long) -> Unit = viewModel::trimCcTrackEdge
    val onDeleteCcTrack: (String) -> Unit = viewModel::deleteCcTrack
}

@OptIn(UnstableApi::class)
@Composable
private fun EditorRouteHost(
    viewModel: StudioViewModel,
    presetsState: UiState<List<CcPreset>>,
    onImportCc: () -> Unit,
    onShareCcXml: (CcPreset) -> Unit,
    onSaveCopyAs: (ExportRecord) -> Unit,
    onNavigateBackHome: () -> Unit,
    autoPreRenderEnabled: Boolean = false,
    preRenderAllClipsEnabled: Boolean = false,
    onToggleAutoPreRender: (Boolean) -> Unit = {},
    onTogglePreRenderAllClips: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val bindings = remember(viewModel) { EditorViewModelBindings(viewModel) }
    val selectedVideo by viewModel.selectedVideo.collectAsStateWithLifecycle()
    val filmstrip by viewModel.filmstripThumbnails.collectAsStateWithLifecycle()
    val clipThumbnails by viewModel.clipThumbnails.collectAsStateWithLifecycle()
    val autosaveStatus by viewModel.autosaveStatus.collectAsStateWithLifecycle()
    val reverseProgress by viewModel.reverseProgress.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val bypassEffects by viewModel.bypassEffects.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    val aspectPreset by viewModel.aspectPreset.collectAsStateWithLifecycle()
    val projectResolution by viewModel.projectResolution.collectAsStateWithLifecycle()
    val projectFps by viewModel.projectFps.collectAsStateWithLifecycle()
    val canvasFitMode by viewModel.canvasFitMode.collectAsStateWithLifecycle()
    val selectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val selectedOverlayId by viewModel.selectedOverlayId.collectAsStateWithLifecycle()
    val selectedEffectId by viewModel.selectedEffectId.collectAsStateWithLifecycle()
    val selectedTextId by viewModel.selectedTextId.collectAsStateWithLifecycle()
    val selectedAudioId by viewModel.selectedAudioId.collectAsStateWithLifecycle()
    val selectedCcTrackId by viewModel.selectedCcTrackId.collectAsStateWithLifecycle()
    val keyframeModeEnabled by viewModel.keyframeModeEnabled.collectAsStateWithLifecycle()
    val selectedKeyframeId by viewModel.selectedKeyframeId.collectAsStateWithLifecycle()
    val selectedVolumeKeyframeId by viewModel.selectedVolumeKeyframeId.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val timelineZoom by viewModel.timelineZoom.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val projectTitle by viewModel.projectTitle.collectAsStateWithLifecycle()
    val customCanvasWidth by viewModel.customCanvasWidth.collectAsStateWithLifecycle()
    val customCanvasHeight by viewModel.customCanvasHeight.collectAsStateWithLifecycle()
    val layoutGlitchNonce by viewModel.layoutGlitchNonce.collectAsStateWithLifecycle()
    val selectedBoneId by viewModel.selectedBoneId.collectAsStateWithLifecycle()
    val isDrawingBoneMode by viewModel.isDrawingBoneMode.collectAsStateWithLifecycle()
    val previewCatalogEffect by viewModel.previewCatalogEffect.collectAsStateWithLifecycle()
    val previewQuality by viewModel.previewQuality.collectAsStateWithLifecycle()
    val autoDroppedTo360p by viewModel.autoDroppedTo360p.collectAsStateWithLifecycle()
    val cachedProxyUris by viewModel.cachedProxyUris.collectAsStateWithLifecycle()
    val isProxyCaching by viewModel.isProxyCaching.collectAsStateWithLifecycle()
    val preRenderProgress by viewModel.preRenderProgress.collectAsStateWithLifecycle()

    var pendingVideoTargetTrack by remember { mutableIntStateOf(0) }
    var pendingAudioTargetTrack by remember { mutableIntStateOf(0) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) viewModel.selectVideo(context, uri) },
    )
    val appendClipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            val target = pendingVideoTargetTrack
            pendingVideoTargetTrack = 0
            if (uri != null) viewModel.selectVideo(context, uri, appendNew = true, targetTrackIndex = target)
        },
    )
    val replaceClipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) viewModel.selectVideo(context, uri, replaceSelectedClip = true) },
    )
    val overlayPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                val mime = context.contentResolver.getType(uri).orEmpty()
                viewModel.addOverlayMedia(context, uri, isVideo = mime.startsWith("video"))
            }
        },
    )
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            val targetSlot = pendingAudioTargetTrack
            pendingAudioTargetTrack = 0
            if (uri != null) viewModel.addAudioTrack(context, uri, targetTrackIndex = targetSlot)
        },
    )
    val multiPresetImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.importPresetsFromUris(context, uris)
            }
        },
    )
    val projectZipShareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
        onResult = { destUri ->
            if (destUri != null) {
                viewModel.writeProjectZipToUri(context, destUri)
            }
        },
    )

    LaunchedEffect(Unit) {
        viewModel.restoreProjectThumbnailsIfNeeded(context)
    }
    val spans = remember(snapshot.clips) { viewModel.clipSpans() }
    val totalDurationMs = remember(snapshot) { viewModel.totalTimelineDurationMs() }

    StudioScreen(
        snapshot = snapshot,
        spans = spans,
        aspectPreset = aspectPreset,
        projectResolution = projectResolution,
        projectFps = projectFps,
        canvasFitMode = canvasFitMode,
        selectedVideo = selectedVideo,
        filmstrip = filmstrip,
        clipThumbnails = clipThumbnails,
        autosaveStatus = autosaveStatus,
        reverseProgress = reverseProgress,
        selectedClipId = selectedClipId,
        selectedOverlayId = selectedOverlayId,
        selectedEffectId = selectedEffectId,
        selectedTextId = selectedTextId,
        selectedAudioId = selectedAudioId,
        keyframeModeEnabled = keyframeModeEnabled,
        selectedKeyframeId = selectedKeyframeId,
        selectedVolumeKeyframeId = selectedVolumeKeyframeId,
        playheadMs = playheadMs,
        totalDurationMs = totalDurationMs,
        timelineZoom = timelineZoom,
        canUndo = canUndo,
        canRedo = canRedo,
        bypassEffects = bypassEffects,
        presetsState = presetsState,
        exportState = exportState,
        onNavigateBackHome = onNavigateBackHome,
        onPickVideo = {
            pendingVideoTargetTrack = 0
            videoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onAppendVideoClip = {
            pendingVideoTargetTrack = 0
            appendClipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onAppendVideoClipToTrack = { trackIdx ->
            pendingVideoTargetTrack = trackIdx
            appendClipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onReplaceClipVideo = {
            replaceClipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onPickOverlayMedia = {
            overlayPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        },
        onPickAudioFile = {
            pendingAudioTargetTrack = 0
            audioPickerLauncher.launch(arrayOf("audio/*"))
        },
        onPickAudioToSlot = { slotIdx ->
            pendingAudioTargetTrack = slotIdx
            audioPickerLauncher.launch(arrayOf("audio/*"))
        },
        onImportCc = onImportCc,
        onSelectClip = bindings.onSelectClip,
        onSelectOverlay = bindings.onSelectOverlay,
        onSelectEffectLayer = bindings.onSelectEffectLayer,
        onSelectText = bindings.onSelectText,
        onSelectAudio = bindings.onSelectAudio,
        onSelectClipKeyframe = bindings.onSelectClipKeyframe,
        onSelectTextKeyframe = bindings.onSelectTextKeyframe,
        onSelectClipVolumeKeyframe = bindings.onSelectClipVolumeKeyframe,
        onSelectAudioVolumeKeyframe = bindings.onSelectAudioVolumeKeyframe,
        onClearAllSelections = bindings.onClearAllSelections,
        onCommitHistory = bindings.onCommitHistory,
        onUpdatePlayhead = bindings.onUpdatePlayhead,
        onUpdateZoom = bindings.onUpdateZoom,
        onUndo = bindings.onUndo,
        onRedo = bindings.onRedo,
        onSplitClip = bindings.onSplitClip,
        onMoveClip = bindings.onMoveClip,
        onMoveClipToTrack = bindings.onMoveClipToTrack,
        onMoveOverlay = bindings.onMoveOverlay,
        onMoveEffect = bindings.onMoveEffect,
        onMoveText = bindings.onMoveText,
        onMoveAudio = bindings.onMoveAudio,
        onMoveAudioToSlot = bindings.onMoveAudioToSlot,
        onTrimClipEdge = bindings.onTrimClipEdge,
        onTrimOverlayEdge = bindings.onTrimOverlayEdge,
        onTrimEffectEdge = bindings.onTrimEffectEdge,
        onTrimTextEdge = bindings.onTrimTextEdge,
        onTrimAudioEdge = bindings.onTrimAudioEdge,
        onAddVideoTrack = bindings.onAddVideoTrack,
        onToggleTrackHidden = bindings.onToggleTrackHidden,
        onToggleTrackLocked = bindings.onToggleTrackLocked,
        onToggleTrackMuted = bindings.onToggleTrackMuted,
        onResizeTrackHeight = bindings.onResizeTrackHeight,
        onDuplicateClip = bindings.onDuplicateClip,
        onDeleteClip = bindings.onDeleteClip,
        onFreezeClip = bindings.onFreezeClip,
        onReverseClip = { viewModel.toggleReverseSelectedClip(context) },
        onReverseMultipleClips = { ids, isBatchAll, revAudio ->
            viewModel.reverseMultipleClips(context, ids, isBatchAll, revAudio)
        },
        onResetClipAll = bindings.onResetClipAll,
        onMoveClipToOverlay = bindings.onMoveClipToOverlay,
        onToggleMuteClip = bindings.onToggleMuteClip,
        onToggleBeat = bindings.onToggleBeat,
        onUpdateVolume = bindings.onUpdateVolume,
        onAddClipVolumeKeyframe = bindings.onAddClipVolumeKeyframe,
        onDeleteClipVolumeKeyframe = bindings.onDeleteClipVolumeKeyframe,
        onDeleteAllClipVolumeKeyframes = bindings.onDeleteAllClipVolumeKeyframes,
        onUpdateSpeed = bindings.onUpdateSpeed,
        onUpdateOpacity = bindings.onUpdateOpacity,
        onUpdateTransform = bindings.onUpdateTransform,
        onFillCanvas = bindings.onFillCanvas,
        onResetTransform = bindings.onResetTransform,
        onApplyPreviewVideoGesture = bindings.onApplyPreviewVideoGesture,
        onUpdateCrop = bindings.onUpdateCrop,
        onUpdateMask = bindings.onUpdateMask,
        onUpdateMotionBlur = bindings.onUpdateMotionBlur,
        onUpdateStabilize = bindings.onUpdateStabilize,
        onUpdateAnimation = bindings.onUpdateAnimation,
        onToggleKeyframeMode = bindings.onToggleKeyframeMode,
        onAddTransformKeyframe = bindings.onAddTransformKeyframe,
        onAddTransformKeyframeAtEdge = bindings.onAddTransformKeyframeAtEdge,
        onDeleteTransformKeyframe = bindings.onDeleteTransformKeyframe,
        onDeleteAllTransformKeyframes = bindings.onDeleteAllTransformKeyframes,
        onToggleKeyframe = bindings.onToggleKeyframe,
        onSetSegmentGraph = bindings.onSetSegmentGraph,
        onApplyEffect = bindings.onApplyEffect,
        onSplitEffect = bindings.onSplitEffect,
        onDuplicateEffect = bindings.onDuplicateEffect,
        onSetEffectObjectTarget = bindings.onSetEffectObjectTarget,
        onDeleteEffect = bindings.onDeleteEffect,
        onApplyCapCutTimeslice = bindings.onApplyCapCutTimeslice,
        onApplyNodeTimeslice = bindings.onApplyNodeTimeslice,
        onSetTimesliceFreezeAtPlayhead = bindings.onSetTimesliceFreezeAtPlayhead,
        onUpdateTimeslice = bindings.onUpdateTimeslice,
        onToggleTimeslicePreview = bindings.onToggleTimeslicePreview,
        onRemoveTimeslice = bindings.onRemoveTimeslice,
        onSaveTimeslicePreset = bindings.onSaveTimeslicePreset,
        onUpdateTransition = bindings.onUpdateTransition,
        onUpdateAdjust = bindings.onUpdateAdjust,
        onAutoAdjust = bindings.onAutoAdjust,
        onResetAdjust = bindings.onResetAdjust,
        onSelectPreset = bindings.onSelectPreset,
        onChangeFilterIntensity = bindings.onChangeFilterIntensity,
        onUpdateOverlay = bindings.onUpdateOverlay,
        onSplitOverlay = bindings.onSplitOverlay,
        onDuplicateOverlay = bindings.onDuplicateOverlay,
        onDeleteOverlay = bindings.onDeleteOverlay,
        onAddTextOrCaption = bindings.onAddTextOrCaption,
        onUpdateTextTrack = bindings.onUpdateTextTrack,
        onUpdateTextTransform = bindings.onUpdateTextTransform,
        onSplitText = bindings.onSplitText,
        onGenerateAutoCaptions = bindings.onGenerateAutoCaptions,
        onDeleteText = bindings.onDeleteText,
        onUpdateAudioVolume = bindings.onUpdateAudioVolume,
        onAddAudioVolumeKeyframe = bindings.onAddAudioVolumeKeyframe,
        onDeleteAudioVolumeKeyframe = bindings.onDeleteAudioVolumeKeyframe,
        onDeleteAllAudioVolumeKeyframes = bindings.onDeleteAllAudioVolumeKeyframes,
        onSplitAudio = bindings.onSplitAudio,
        onDuplicateAudio = bindings.onDuplicateAudio,
        onDeleteAudio = bindings.onDeleteAudio,
        onToggleEndingCard = bindings.onToggleEndingCard,
        onSelectAspect = bindings.onSelectAspect,
        onSelectBg = bindings.onSelectBg,
        onCycleCanvasFit = bindings.onCycleCanvasFit,
        onToggleBypass = bindings.onToggleBypass,
        onStartExport = bindings.onStartExport,
        onStartTestPreviewExport = bindings.onStartTestPreviewExport,
        onCancelExport = bindings.onCancelExport,
        onResetExportState = bindings.onResetExportState,
        onSaveCopyAs = onSaveCopyAs,
        onShowToast = bindings.onShowToast,
        customCanvasWidth = customCanvasWidth,
        customCanvasHeight = customCanvasHeight,
        layoutGlitchNonce = layoutGlitchNonce,
        selectedBoneId = selectedBoneId,
        isDrawingBoneMode = isDrawingBoneMode,
        previewCatalogEffect = previewCatalogEffect,
        onSwitchEditorLayout = bindings.onSwitchEditorLayout,
        onToggleDrawBonesMode = bindings.onToggleDrawBonesMode,
        onAddBoneAtPreview = bindings.onAddBoneAtPreview,
        onCreateRootBone = bindings.onCreateRootBone,
        onCreateChildBone = bindings.onCreateChildBone,
        onSelectBone = bindings.onSelectBone,
        onUpdateBone = bindings.onUpdateBone,
        onDeleteBone = bindings.onDeleteBone,
        onAttachBoneToSelected = bindings.onAttachBoneToSelected,
        onPreviewCatalogEffect = bindings.onPreviewCatalogEffect,
        onAddEffectFromCatalog = bindings.onAddEffectFromCatalog,
        onApplyOrUpdateCutCatalogEffect = bindings.onApplyOrUpdateCutCatalogEffect,
        onToggleEffectEnabled = bindings.onToggleEffectEnabled,
        onMoveEffectOrder = bindings.onMoveEffectOrder,
        onUpdateEffectParams = bindings.onUpdateEffectParams,
        onResetEffectParams = bindings.onResetEffectParams,
        onToggleEffectFavorite = bindings.onToggleEffectFavorite,
        onSetFitPresetToClip = bindings.onSetFitPresetToClip,
        onApplyPresetWithFit = bindings.onApplyPresetWithFit,
        onTogglePresetFavorite = bindings.onTogglePresetFavorite,
        onSetPresetFolder = bindings.onSetPresetFolder,
        onImportMultiplePresets = { multiPresetImportLauncher.launch(arrayOf("*/*")) },
        onToggleCcEnabled = bindings.onToggleCcEnabled,
        onUpdateClipCcLive = bindings.onUpdateClipCcLive,
        onSaveClipCc = bindings.onSaveClipCc,
        onRemoveClipCc = bindings.onRemoveClipCc,
        onRenameCc = bindings.onRenameCc,
        onDuplicateCc = bindings.onDuplicateCc,
        onShareCcXml = onShareCcXml,
        onDeleteCc = bindings.onDeleteCc,
        onApplyCompositionSettings = bindings.onApplyCompositionSettings,
        onFlipSelectedHorizontal = bindings.onFlipSelectedHorizontal,
        onFlipSelectedVertical = bindings.onFlipSelectedVertical,
        onApplyCanvasFitToSelected = bindings.onApplyCanvasFitToSelected,
        onToggleClippingMaskSelected = bindings.onToggleClippingMaskSelected,
        onToggleMagneticSnapping = bindings.onToggleMagneticSnapping,
        onPreRenderPreview = {
            viewModel.preRenderPreviewCache(
                context = context,
                includeAllClips = preRenderAllClipsEnabled,
                onlySelectedClip = false,
            )
        },
        onShareProjectZip = {
            val safeName = projectTitle.ifBlank { "LUNA_Project" }
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            projectZipShareLauncher.launch("$safeName.zip")
        },
        onUpdateSelectedClipProProps = bindings.onUpdateSelectedClipProProps,
        previewQuality = previewQuality,
        autoDroppedTo360p = autoDroppedTo360p,
        cachedProxyUris = cachedProxyUris,
        isProxyCaching = isProxyCaching,
        onChangePreviewQuality = bindings.onSetPreviewQuality,
        onReportPreviewFrameDrop = bindings.onReportPreviewFrameDrop,
        onRecoverPreviewQuality = bindings.onRecoverPreviewQuality,
        onScheduleProxyCacheRefresh = {
            viewModel.scheduleProxyCacheRefresh(
                context = context,
                autoEnabled = autoPreRenderEnabled,
                includeAllClips = preRenderAllClipsEnabled,
            )
        },
        preRenderProgress = preRenderProgress,
        autoPreRenderEnabled = autoPreRenderEnabled,
        preRenderAllClipsEnabled = preRenderAllClipsEnabled,
        onToggleAutoPreRender = onToggleAutoPreRender,
        onTogglePreRenderAllClips = onTogglePreRenderAllClips,
        onStartPreRenderSelected = {
            viewModel.preRenderPreviewCache(
                context = context,
                includeAllClips = true,
                onlySelectedClip = true,
            )
        },
        onCancelPreRender = { viewModel.cancelPreRender() },
        onClearPreRenderCache = { viewModel.clearPreRenderCache(context) },
        onRefreshPreRenderStats = { viewModel.refreshPreRenderStats(context) },
        selectedCcTrackId = selectedCcTrackId,
        onSelectCcTrack = bindings.onSelectCcTrack,
        onToggleCcTrackEnabled = bindings.onToggleCcTrackEnabled,
        onToggleCcLayerEnabled = bindings.onToggleCcLayerEnabled,
        onUpdateCcTrackIntensity = bindings.onUpdateCcTrackIntensity,
        onMoveCcTrack = bindings.onMoveCcTrack,
        onTrimCcTrackEdge = bindings.onTrimCcTrackEdge,
        onDeleteCcTrack = bindings.onDeleteCcTrack,
    )
}

@Composable
private fun LunaBottomBar(
    destinations: List<LunaDestination<*>>,
    isSelected: (LunaDestination<*>) -> Boolean,
    onNavigate: (LunaDestination<*>) -> Unit,
    onCenterCreateClick: () -> Unit,
    christmasGlass: Boolean = false,
    reduceMotion: Boolean = false,
) {
    if (christmasGlass) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            LiquidGlassContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp),
                shape = RoundedCornerShape(24.dp),
                reduceMotion = reduceMotion,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    destinations.take(2).forEach { item ->
                        BottomBarItem(item, isSelected(item), christmasGlass = true) { onNavigate(item) }
                    }
                    Spacer(modifier = Modifier.size(62.dp))
                    destinations.drop(2).forEach { item ->
                        BottomBarItem(item, isSelected(item), christmasGlass = true) { onNavigate(item) }
                    }
                }
            }

            com.example.ui.home.LunaGlowIconBadge(
                colors = listOf(LunaMint, CyberCyan),
                size = 56.dp,
                glowAlpha = 0.45f,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-12).dp)
                    .clip(CircleShape)
                    .clickable(onClick = onCenterCreateClick)
                    .testTag("bottom_bar_create_plus"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Create New LUNA Project",
                    tint = ObsidianBackground,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    } else {
        Surface(
            color = ObsidianSurface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.09f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    destinations.take(2).forEach { item ->
                        BottomBarItem(item, isSelected(item), christmasGlass = false) { onNavigate(item) }
                    }
                    Spacer(modifier = Modifier.size(62.dp))
                    destinations.drop(2).forEach { item ->
                        BottomBarItem(item, isSelected(item), christmasGlass = false) { onNavigate(item) }
                    }
                }

                // Centered elevated Mint-Cyan glowing '+' Circle Button
                com.example.ui.home.LunaGlowIconBadge(
                    colors = listOf(LunaMint, CyberCyan),
                    size = 56.dp,
                    glowAlpha = 0.36f,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (-10).dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCenterCreateClick)
                        .testTag("bottom_bar_create_plus"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Create New LUNA Project",
                        tint = ObsidianBackground,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBarItem(
    item: LunaDestination<*>,
    selected: Boolean,
    christmasGlass: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when {
        selected -> LunaMint
        christmasGlass -> Color.White.copy(alpha = 0.85f)
        else -> Color(0xFFA7ACC4)
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (selected && !christmasGlass) {
                    Modifier.background(LunaMint.copy(alpha = 0.14f))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(item.testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
            contentDescription = stringResource(item.labelRes),
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(item.labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}
