// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.framework.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import org.grove.guard.installer.R
import org.grove.guard.installer.domain.engine.usecase.GetAppIconUseCase
import org.grove.guard.installer.domain.notification.SessionNotifier
import org.grove.guard.installer.domain.session.model.ProgressEntity
import org.grove.guard.installer.domain.session.repository.InstallerSessionRepository
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository
import org.grove.guard.installer.domain.settings.repository.BooleanSetting
import org.grove.guard.installer.framework.notification.builder.AnimationContext
import org.grove.guard.installer.framework.notification.builder.InstallState
import org.grove.guard.installer.framework.notification.builder.InstallerNotificationBuilder
import org.grove.guard.installer.framework.notification.builder.LegacyNotificationBuilder
import org.grove.guard.installer.framework.notification.builder.MiIslandNotificationBuilder
import org.grove.guard.installer.framework.notification.builder.ModernNotificationBuilder
import org.grove.guard.installer.framework.notification.builder.NotificationPayload
import org.grove.guard.installer.framework.notification.builder.UserSettings
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import timber.log.Timber

class SessionNotifierImpl(
    private val context: Context,
    private val session: InstallerSessionRepository,
    private val appSettingsRepo: AppSettingsRepository,
    getAppIcon: GetAppIconUseCase,
) : SessionNotifier {

    private companion object {
        const val MINIMUM_VISIBILITY_DURATION_MS = 400L
        const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L
        const val PROGRESS_UPDATE_THRESHOLD = 0.03f
    }

    private data class NotificationSettings(
        val showDialog: Boolean,
        val showLiveActivity: Boolean,
        val showMiIsland: Boolean,
        val miIslandOuterGlow: Boolean,
        val preferSystemIcon: Boolean,
        val preferDynamicColor: Boolean,
    )

    private val notificationManager = NotificationManagerCompat.from(context)
    private val notificationId = session.id.hashCode() and Int.MAX_VALUE
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Internal state flow to decouple data layer pushes from UI rendering ticks
    private val stateFlow = MutableStateFlow<Pair<ProgressEntity, Boolean>?>(null)
    private var isObserving = false
    private var sessionStartTime: Long = 0L

    // Throttling state
    private var lastNotificationUpdateTime = 0L
    private var lastProgressValue = -1f
    private var lastProgressClass: KClass<out ProgressEntity>? = null
    private var lastLogLine: String? = null
    private var lastNotifiedEntity: ProgressEntity? = null
    private var currentInstallKey: String? = null
    private var currentInstallStartTime: Long = 0L

    // Delegated Builders utilizing the Strategy Interface
    private val helper by lazy { NotificationHelper(context, session, getAppIcon) }

    override fun updateState(progress: ProgressEntity, background: Boolean) {
        stateFlow.value = Pair(progress, background)
        if (!isObserving) {
            isObserving = true
            startInternalObserver()
        }
    }

    override fun showToast(message: String) {
        scope.launch(Dispatchers.Main) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun cancel() {
        notificationManager.cancel(notificationId)
    }

    @SuppressLint("MissingPermission")
    private fun startInternalObserver() {
        createNotificationChannels()
        sessionStartTime = System.currentTimeMillis()

        scope.launch {
            val settings = NotificationSettings(
                showDialog = appSettingsRepo.getBoolean(BooleanSetting.ShowDialogWhenPressingNotification, true).first(),
                showLiveActivity = appSettingsRepo.getBoolean(BooleanSetting.ShowLiveActivity, false).first(),
                showMiIsland = appSettingsRepo.getBoolean(BooleanSetting.ShowMiIsland, false).first(),
                miIslandOuterGlow = appSettingsRepo.getBoolean(BooleanSetting.ShowMiIslandOuterGlow, true).first(),
                preferSystemIcon = appSettingsRepo.getBoolean(BooleanSetting.PreferSystemIconForInstall, false).first(),
                preferDynamicColor = appSettingsRepo.getBoolean(BooleanSetting.LiveActivityDynColorFollowPkgIcon, false).first(),
            )

            val isModernEligible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            val canAnimate = isModernEligible && settings.showLiveActivity && !settings.showMiIsland

            val activeBuilder: InstallerNotificationBuilder = when {
                settings.showMiIsland -> MiIslandNotificationBuilder(context, session, helper)
                isModernEligible && settings.showLiveActivity -> ModernNotificationBuilder(context, session, helper)
                else -> LegacyNotificationBuilder(context, session, helper)
            }

            val ticker = flow {
                while (true) {
                    emit(Unit)
                    delay(200.milliseconds)
                }
            }

            combine(stateFlow.filterNotNull(), ticker) { state, _ -> state }
                .distinctUntilChanged { old, new ->
                    if (old.first != new.first || old.second != new.second) return@distinctUntilChanged false
                    if (canAnimate) {
                        val installing = new.first as? ProgressEntity.Installing
                        val shouldAnimate =
                            installing != null && installing.writeProgress == null && new.second
                        return@distinctUntilChanged !shouldAnimate
                    }
                    return@distinctUntilChanged true
                }.collect { (progress, background) ->

                    // UI Animation logic extracted from data layer
                    var fakeItemProgress = 0f
                    if (progress is ProgressEntity.Installing && progress.writeProgress == null) {
                        val key = "${progress.current}|${progress.total}|${progress.appLabel}"
                        if (currentInstallKey != key) {
                            currentInstallKey = key
                            currentInstallStartTime = System.currentTimeMillis()
                        }
                        fakeItemProgress =
                            (1f - 1f / (1f + (System.currentTimeMillis() - currentInstallStartTime) / 3000f)).coerceAtMost(0.95f)
                    } else {
                        currentInstallKey = null
                    }

                    if (background) {
                        val isSameState = lastNotifiedEntity?.let { it::class == progress::class } == true
                        val currentRequiresAnimation =
                            canAnimate && progress is ProgressEntity.Installing && progress.writeProgress == null

                        // Pack all context into a single consistent payload
                        val payload = NotificationPayload(
                            state = InstallState(
                                progress = progress,
                                background = true,
                                isSameState = isSameState,
                            ),
                            settings = UserSettings(
                                showDialog = settings.showDialog,
                                preferSystemIcon = settings.preferSystemIcon,
                                preferDynamicColor = settings.preferDynamicColor,
                                miIslandOuterGlow = settings.miIslandOuterGlow,
                            ),
                            animation = AnimationContext(
                                fakeItemProgress = fakeItemProgress,
                            ),
                        )

                        // Delegate to the correct builder strategy
                        val notification = activeBuilder.build(payload)

                        setNotificationThrottled(
                            notification,
                            progress,
                            currentRequiresAnimation,
                        )

                        val elapsedTime = System.currentTimeMillis() - sessionStartTime
                        if (elapsedTime < MINIMUM_VISIBILITY_DURATION_MS && progress !is ProgressEntity.Finish &&
                            progress !is ProgressEntity.InstallSuccess &&
                            progress !is ProgressEntity.InstallCompleted
                        ) {
                            delay((MINIMUM_VISIBILITY_DURATION_MS - elapsedTime).milliseconds)
                        }
                    } else {
                        setNotificationThrottled(
                            notification = null,
                            progress = progress,
                        )
                    }
                }
        }
    }

    private fun createNotificationChannels() {
        val channels = listOf(
            NotificationChannelCompat.Builder(
                NotificationHelper.Channel.InstallerChannel.value,
                NotificationManagerCompat.IMPORTANCE_HIGH,
            )
                .setName(context.getString(R.string.installer_channel_name))
                .setDescription(context.getString(R.string.installer_channel_name_desc))
                .build(),
            NotificationChannelCompat.Builder(
                NotificationHelper.Channel.InstallerProgressChannel.value,
                NotificationManagerCompat.IMPORTANCE_LOW,
            )
                .setName(context.getString(R.string.installer_progress_channel_name))
                .setDescription(context.getString(R.string.installer_progress_channel_name_desc))
                .build(),
            NotificationChannelCompat.Builder(
                NotificationHelper.Channel.InstallerLiveChannel.value,
                NotificationManagerCompat.IMPORTANCE_HIGH,
            )
                .setName(context.getString(R.string.installer_live_channel_name))
                .setDescription(context.getString(R.string.installer_live_channel_name_desc))
                .build(),
        )
        channels.forEach { notificationManager.createNotificationChannel(it) }
    }

    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    private fun setNotificationThrottled(
        notification: Notification?,
        progress: ProgressEntity,
        requiresAnimation: Boolean = false,
    ) {
        if (notification == null) {
            setNotificationImmediate(null)
            lastProgressValue = -1f
            lastProgressClass = null
            lastLogLine = null
            lastNotifiedEntity = null
            lastNotificationUpdateTime = 0
            return
        }

        val currentTime = System.currentTimeMillis()
        val timeSinceLastUpdate = currentTime - lastNotificationUpdateTime
        val isCriticalState =
            progress is ProgressEntity.InstallSuccess || progress is ProgressEntity.InstallFailed ||
                progress is ProgressEntity.InstallCompleted ||
                progress is ProgressEntity.InstallAnalysedSuccess ||
                progress is ProgressEntity.InstallResolvedFailed ||
                progress is ProgressEntity.InstallAnalysedFailed ||
                progress is ProgressEntity.InstallWaitingUnknownSource
        // A stage transition must be visible immediately. The interval throttle is only for
        // repeated updates within the same stage; otherwise fast resolve -> analyse transitions
        // can leave the notification showing the stale resolving state indefinitely.
        val isStageChanged = lastProgressClass != progress::class
        val isDataChanged = progress != lastNotifiedEntity

        if (progress is ProgressEntity.InstallingModule) {
            val currentLine = progress.output.lastOrNull()
            if (currentLine != lastLogLine && timeSinceLastUpdate > NOTIFICATION_UPDATE_INTERVAL_MS) {
                lastLogLine = currentLine
                setNotificationImmediate(notification)
                lastNotificationUpdateTime = currentTime
            }
            return
        }

        val currentProgress = when (progress) {
            is ProgressEntity.InstallPreparing -> progress.progress
            is ProgressEntity.Installing -> progress.overallProgress() ?: -1f
            else -> -1f
        }
        val previousInstalling = lastNotifiedEntity as? ProgressEntity.Installing
        val installingItemChanged =
            progress is ProgressEntity.Installing &&
                previousInstalling != null &&
                (
                    progress.current != previousInstalling.current ||
                        progress.total != previousInstalling.total ||
                        progress.appLabel != previousInstalling.appLabel
                    )

        val shouldUpdate = when {
            isCriticalState -> isDataChanged

            isStageChanged -> true

            installingItemChanged -> true

            timeSinceLastUpdate < NOTIFICATION_UPDATE_INTERVAL_MS -> false

            progress is ProgressEntity.Installing && currentProgress >= 0f -> {
                lastProgressValue < 0f ||
                    currentProgress < lastProgressValue ||
                    currentProgress - lastProgressValue >= PROGRESS_UPDATE_THRESHOLD ||
                    currentProgress >= 0.99f
            }

            progress is ProgressEntity.Installing -> requiresAnimation

            currentProgress < 0 -> true

            else ->
                currentProgress > lastProgressValue &&
                    ((currentProgress - lastProgressValue) >= PROGRESS_UPDATE_THRESHOLD || currentProgress >= 0.99f)
        }

        if (shouldUpdate) {
            setNotificationImmediate(notification)
            lastNotificationUpdateTime = currentTime
            if (currentProgress >= 0) lastProgressValue = currentProgress
            lastProgressClass = progress::class
            lastNotifiedEntity = progress
        }
    }

    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    private fun setNotificationImmediate(
        notification: Notification?,
    ) {
        if (notification == null) {
            notificationManager.cancel(notificationId)
        } else {
            notificationManager.notify(notificationId, notification)
        }
    }

    override suspend fun cleanup() {
        cancel()
        scope.cancel() // Cancel the internal observer
    }
}
