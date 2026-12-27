package com.example

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppThemeMode
import com.example.schedules.ScheduleNotificationHelper
import com.example.schedules.ScheduleRunnerService
import com.example.ui.MainViewModel
import com.example.ui.SkyPilotRoot
import com.example.ui.theme.SkyPilotTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handlePendingScheduleIntent(intent)
        setContent {
            val savedConfig by viewModel.savedConfig.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (savedConfig.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            SkyPilotTheme(
                darkTheme = darkTheme,
                dynamicColor = savedConfig.dynamicColorEnabled
            ) {
                SkyPilotRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePendingScheduleIntent(intent)
    }

    private fun handlePendingScheduleIntent(intent: Intent?) {
        val scheduleId = intent?.getLongExtra(ScheduleNotificationHelper.EXTRA_PENDING_SCHEDULE_ID, -1L) ?: -1L
        if (scheduleId <= 0L) return
        val itemId = intent?.getLongExtra(ScheduleNotificationHelper.EXTRA_PENDING_QUEUE_ITEM_ID, -1L) ?: -1L
        intent?.removeExtra(ScheduleNotificationHelper.EXTRA_PENDING_SCHEDULE_ID)
        intent?.removeExtra(ScheduleNotificationHelper.EXTRA_PENDING_QUEUE_ITEM_ID)
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            return
        }
        ScheduleNotificationHelper.cancelLockedNotification(this, scheduleId)
        ScheduleRunnerService.start(this, scheduleId, itemId)
    }
}
