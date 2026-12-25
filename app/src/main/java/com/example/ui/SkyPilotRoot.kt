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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AgentPhase
import com.example.model.AppTab
import com.example.ui.screens.ApiScreen
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft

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

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val savedConfig by viewModel.savedConfig.collectAsStateWithLifecycle()
    val draftConfig by viewModel.draftConfig.collectAsStateWithLifecycle()
    val testState by viewModel.testState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val activeGoal by viewModel.activeGoal.collectAsStateWithLifecycle()
    val currentStep by viewModel.currentStep.collectAsStateWithLifecycle()
    val commandInput by viewModel.commandInput.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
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
                Lifecycle.Event.ON_RESUME -> viewModel.refreshPermissions()
                Lifecycle.Event.ON_STOP -> viewModel.onUiStopped(
                    isChangingConfigurations = activity?.isChangingConfigurations == true
                )
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = selectedTab != AppTab.CONSOLE) {
        viewModel.selectTab(AppTab.CONSOLE)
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
        NavDestination(AppTab.SETTINGS, R.string.tab_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
        NavDestination(AppTab.SETUP, R.string.tab_setup, Icons.Filled.Checklist, Icons.Outlined.Checklist)
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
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
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = BrandBlue,
                                    selectedTextColor = BrandBlue,
                                    indicatorColor = BrandBlueSoft,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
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
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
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
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = BrandBlue,
                                    selectedTextColor = BrandBlue,
                                    indicatorColor = BrandBlueSoft,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("rail_${dest.tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        AppTab.CONSOLE -> ConsoleScreen(
                            config = savedConfig,
                            permissions = permissions,
                            phase = phase,
                            activeGoal = activeGoal,
                            currentStep = currentStep,
                            commandInput = commandInput,
                            logs = logs,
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
                            onOpenSettings = { viewModel.selectTab(AppTab.SETTINGS) }
                        )

                        AppTab.API -> ApiScreen(
                            config = draftConfig,
                            testState = testState,
                            onApplyPreset = viewModel::applyPreset,
                            onFormatChange = viewModel::updateProviderFormat,
                            onBaseUrlChange = viewModel::updateBaseUrl,
                            onApiKeyChange = viewModel::updateApiKey,
                            onModelNameChange = viewModel::updateModelName,
                            onTestAndSave = viewModel::testAndSaveConfig
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            config = draftConfig,
                            onPerceptionModeChange = viewModel::updatePerceptionMode,
                            onMaxStepsChange = viewModel::updateMaxSteps,
                            onHandsFreeMicChange = viewModel::updateHandsFreeMic,
                            onSpokenRepliesChange = viewModel::updateSpokenRepliesEnabled,
                            onFastThinkingChange = viewModel::updateFastThinkingEnabled,
                            onVoiceLanguageChange = viewModel::updateVoiceLanguage,
                            voiceModelState = voiceModelState,
                            onDownloadVoiceModel = viewModel::downloadVoiceModel,
                            onCancelVoiceModelDownload = viewModel::cancelVoiceModelDownload,
                            onDeleteVoiceModel = viewModel::deleteVoiceModel,
                            onCustomInstructionsChange = viewModel::updateCustomInstructions,
                            onRemoveMemoryFactAt = viewModel::removeMemoryFactAt,
                            onClearMemoryFacts = viewModel::clearMemoryFacts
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
                            onOpenAppInfo = { openAppInfo(context) }
                        )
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
