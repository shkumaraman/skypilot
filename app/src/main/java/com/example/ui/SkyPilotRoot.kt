package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.BuildConfig
import com.example.R
import com.example.model.AgentPhase
import com.example.model.AppTab
import com.example.model.DrawerDestination
import com.example.ui.screens.ApiScreen
import com.example.ui.screens.AppSettingsScreen
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.HelpFeedbackScreen
import com.example.ui.screens.SchedulesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import kotlinx.coroutines.launch

private data class NavDestination(
    val tab: AppTab,
    val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
)

@Composable
fun SkyPilotRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val schedulesViewModel: SchedulesViewModel = viewModel()

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val activeDrawerPage by viewModel.activeDrawerPage.collectAsStateWithLifecycle()
    val savedConfig by viewModel.savedConfig.collectAsStateWithLifecycle()
    val draftConfig by viewModel.draftConfig.collectAsStateWithLifecycle()
    val testState by viewModel.testState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val activeGoal by viewModel.activeGoal.collectAsStateWithLifecycle()
    val currentStep by viewModel.currentStep.collectAsStateWithLifecycle()
    val commandInput by viewModel.commandInput.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val taskPlan by viewModel.taskPlan.collectAsStateWithLifecycle()
    val isOrbVisible by viewModel.isOrbVisible.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isMicReady by viewModel.isMicReady.collectAsStateWithLifecycle()
    val isSpeakingTts by viewModel.isSpeakingTts.collectAsStateWithLifecycle()
    val micLevel by viewModel.micLevel.collectAsStateWithLifecycle()
    val partialSpeech by viewModel.partialSpeech.collectAsStateWithLifecycle()
    val speechError by viewModel.speechError.collectAsStateWithLifecycle()
    val voiceModelState by viewModel.voiceModelState.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refreshPermissions()
                    schedulesViewModel.refreshExactAlarmState()
                }
                Lifecycle.Event.ON_STOP -> viewModel.onUiStopped(
                    isChangingConfigurations = activity?.isChangingConfigurations == true
                )
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = drawerState.isOpen || activeDrawerPage != null || selectedTab != AppTab.CONSOLE) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            activeDrawerPage != null -> viewModel.closeDrawerPage()
            else -> viewModel.selectTab(AppTab.CONSOLE)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            viewModel.onMicPermissionGranted()
        }
    }

    val micForOrbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted && Settings.canDrawOverlays(context)) {
            viewModel.launchFloatingOrbOnly { activity?.moveTaskToBack(true) }
        }
    }

    val micOnlyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val notificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val callPhoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.onMediaProjectionResult(result.resultCode, result.data!!)
        }
        viewModel.refreshPermissions()
    }

    val destinations = listOf(
        NavDestination(AppTab.CONSOLE, R.string.tab_console, Icons.Filled.Home, Icons.Outlined.Home),
        NavDestination(AppTab.API, R.string.tab_api, Icons.Filled.Key, Icons.Outlined.Key),
        NavDestination(AppTab.SETTINGS, R.string.tab_settings, Icons.Filled.Tune, Icons.Outlined.Tune),
        NavDestination(AppTab.SETUP, R.string.tab_setup, Icons.Filled.Checklist, Icons.Outlined.Checklist)
    )

    val openDrawer: () -> Unit = {
        scope.launch { drawerState.open() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = activeDrawerPage == null,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.widthIn(max = 320.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Image(
                            painter = painterResource(R.drawable.skypilot_logo),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .padding(7.dp)
                                .size(30.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))

                NavigationDrawerItem(
                    label = { Text(text = stringResource(R.string.drawer_schedules)) },
                    icon = {
                        Icon(
                            imageVector = if (activeDrawerPage == DrawerDestination.SCHEDULES) {
                                Icons.Filled.Schedule
                            } else {
                                Icons.Outlined.Schedule
                            },
                            contentDescription = null
                        )
                    },
                    selected = activeDrawerPage == DrawerDestination.SCHEDULES,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.openDrawerPage(DrawerDestination.SCHEDULES)
                    },
                    modifier = Modifier
                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                        .testTag("drawer_schedules")
                )

                Spacer(modifier = Modifier.height(4.dp))

                NavigationDrawerItem(
                    label = { Text(text = stringResource(R.string.drawer_settings)) },
                    icon = {
                        Icon(
                            imageVector = if (activeDrawerPage == DrawerDestination.APP_SETTINGS) {
                                Icons.Filled.Settings
                            } else {
                                Icons.Outlined.Settings
                            },
                            contentDescription = null
                        )
                    },
                    selected = activeDrawerPage == DrawerDestination.APP_SETTINGS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.openDrawerPage(DrawerDestination.APP_SETTINGS)
                    },
                    modifier = Modifier
                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                        .testTag("drawer_settings")
                )

                Spacer(modifier = Modifier.height(4.dp))

                NavigationDrawerItem(
                    label = { Text(text = stringResource(R.string.drawer_help_feedback)) },
                    icon = {
                        Icon(
                            imageVector = if (activeDrawerPage == DrawerDestination.HELP_FEEDBACK) {
                                Icons.AutoMirrored.Filled.HelpOutline
                            } else {
                                Icons.AutoMirrored.Outlined.HelpOutline
                            },
                            contentDescription = null
                        )
                    },
                    selected = activeDrawerPage == DrawerDestination.HELP_FEEDBACK,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.openDrawerPage(DrawerDestination.HELP_FEEDBACK)
                    },
                    modifier = Modifier
                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                        .testTag("drawer_help_feedback")
                )
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            val showPrimaryNav = activeDrawerPage == null

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showPrimaryNav && !useRail) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            destinations.forEach { dest ->
                                val selected = dest.tab == selectedTab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.activeIcon else dest.inactiveIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(text = stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("nav_${dest.tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showPrimaryNav && useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            destinations.forEach { dest ->
                                val selected = dest.tab == selectedTab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.activeIcon else dest.inactiveIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(text = stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("rail_${dest.tab.name.lowercase()}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (activeDrawerPage) {
                            DrawerDestination.SCHEDULES -> SchedulesScreen(
                                viewModel = schedulesViewModel,
                                onBack = viewModel::closeDrawerPage
                            )

                            DrawerDestination.APP_SETTINGS -> AppSettingsScreen(
                                config = draftConfig,
                                onThemeModeChange = viewModel::updateThemeMode,
                                onDynamicColorChange = viewModel::updateDynamicColorEnabled,
                                onBack = viewModel::closeDrawerPage
                            )

                            DrawerDestination.HELP_FEEDBACK -> HelpFeedbackScreen(
                                config = savedConfig,
                                permissions = permissions,
                                onBack = viewModel::closeDrawerPage
                            )

                            null -> when (selectedTab) {
                                AppTab.CONSOLE -> ConsoleScreen(
                                    config = savedConfig,
                                    permissions = permissions,
                                    phase = phase,
                                    activeGoal = activeGoal,
                                    currentStep = currentStep,
                                    commandInput = commandInput,
                                    logs = logs,
                                    taskPlan = taskPlan,
                                    isOrbVisible = isOrbVisible,
                                    isListening = isListening,
                                    isMicReady = isMicReady,
                                    isSpeakingTts = isSpeakingTts,
                                    micLevel = micLevel,
                                    partialSpeech = partialSpeech,
                                    speechError = speechError,
                                    onCommandChange = viewModel::updateCommandInput,
                                    onQuickPrompt = viewModel::applyQuickPrompt,
                                    onStartOrSubmit = {
                                        if (phase is AgentPhase.AwaitingAnswer) {
                                            viewModel.resolveAnswer(commandInput)
                                        } else if (commandInput.isNotBlank()) {
                                            viewModel.submitCommandOrLaunchOrb {}
                                        } else if (!permissions.overlayEnabled) {
                                            viewModel.selectTab(AppTab.SETUP)
                                        } else if (!permissions.micGranted) {
                                            micForOrbLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            viewModel.launchFloatingOrbOnly {
                                                activity?.moveTaskToBack(true)
                                            }
                                        }
                                    },
                                    onToggleScreenCast = {
                                        if (permissions.mediaProjectionReady) {
                                            viewModel.stopMediaProjection()
                                        } else {
                                            val manager = context.getSystemService(MediaProjectionManager::class.java)
                                            projectionLauncher.launch(manager.createScreenCaptureIntent())
                                        }
                                    },
                                    onMicClick = {
                                        if (permissions.micGranted) {
                                            viewModel.toggleMic()
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    onClearSpeechError = viewModel::clearSpeechError,
                                    onTogglePause = viewModel::togglePause,
                                    onStop = viewModel::stopAgent,
                                    onConfirmApprove = { viewModel.resolveConfirm(true) },
                                    onConfirmCancel = { viewModel.resolveConfirm(false) },
                                    onClearLogs = viewModel::clearLogs,
                                    onOpenApi = { viewModel.selectTab(AppTab.API) },
                                    onOpenSetup = { viewModel.selectTab(AppTab.SETUP) },
                                    onOpenSettings = { viewModel.selectTab(AppTab.SETTINGS) },
                                    onMenuClick = openDrawer
                                )

                                AppTab.API -> ApiScreen(
                                    config = draftConfig,
                                    testState = testState,
                                    onApplyPreset = viewModel::applyPreset,
                                    onFormatChange = viewModel::updateProviderFormat,
                                    onBaseUrlChange = viewModel::updateBaseUrl,
                                    onApiKeyChange = viewModel::updateApiKey,
                                    onModelNameChange = viewModel::updateModelName,
                                    onTestAndSave = viewModel::testAndSaveConfig,
                                    onMenuClick = openDrawer
                                )

                                AppTab.SETTINGS -> SettingsScreen(
                                    config = draftConfig,
                                    onPerceptionModeChange = viewModel::updatePerceptionMode,
                                    onMaxStepsChange = viewModel::updateMaxSteps,
                                    onHandsFreeMicChange = viewModel::updateHandsFreeMic,
                                    onSpokenRepliesChange = viewModel::updateSpokenRepliesEnabled,
                                    onFastThinkingChange = viewModel::updateFastThinkingEnabled,
                                    onWebSearchChange = viewModel::updateWebSearchEnabled,
                                    onVoiceLanguageChange = viewModel::updateVoiceLanguage,
                                    voiceModelState = voiceModelState,
                                    onDownloadVoiceModel = viewModel::downloadVoiceModel,
                                    onCancelVoiceModelDownload = viewModel::cancelVoiceModelDownload,
                                    onDeleteVoiceModel = viewModel::deleteVoiceModel,
                                    onCustomInstructionsChange = viewModel::updateCustomInstructions,
                                    onRemoveMemoryFactAt = viewModel::removeMemoryFactAt,
                                    onClearMemoryFacts = viewModel::clearMemoryFacts,
                                    onMenuClick = openDrawer
                                )

                                AppTab.SETUP -> SetupScreen(
                                    permissions = permissions,
                                    onOpenAccessibilitySettings = { openAccessibilitySettings(context) },
                                    onOpenOverlaySettings = { openOverlaySettings(context) },
                                    onPreviewOverlay = viewModel::previewOverlay,
                                    onRequestMicPermission = {
                                        micOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                    onRequestNotificationsPermission = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onRequestContactsPermission = {
                                        contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                                    },
                                    onRequestCallPhonePermission = {
                                        callPhoneLauncher.launch(Manifest.permission.CALL_PHONE)
                                    },
                                    onOpenNotificationListenerSettings = { openNotificationListenerSettings(context) },
                                    onOpenWriteSettings = { openWriteSettings(context) },
                                    onOpenDndPolicySettings = { openDndPolicySettings(context) },
                                    onOpenExactAlarmSettings = { openExactAlarmSettings(context) },
                                    onOpenAppInfo = { openAppInfo(context) },
                                    onMenuClick = openDrawer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun openAccessibilitySettings(context: Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openAppInfo(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openNotificationListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openWriteSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_WRITE_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openDndPolicySettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
