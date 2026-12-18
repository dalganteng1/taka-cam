package com.takacam.pro.data

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Platform adapter so DndController's save/restore state machine can be unit-tested
 * deterministically on the JVM without Android framework mocks.
 */
interface DndPlatformAdapter {
    fun isPolicyAccessGranted(): Boolean
    fun getCurrentInterruptionFilter(): Int
    fun setInterruptionFilter(filter: Int)
}

private class AndroidDndPlatformAdapter(context: Context) : DndPlatformAdapter {
    private val notificationManager =
        context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override fun isPolicyAccessGranted(): Boolean {
        return runCatching {
            notificationManager?.isNotificationPolicyAccessGranted == true
        }.getOrDefault(false)
    }

    override fun getCurrentInterruptionFilter(): Int {
        return runCatching {
            notificationManager?.currentInterruptionFilter
                ?: NotificationManager.INTERRUPTION_FILTER_ALL
        }.getOrDefault(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    override fun setInterruptionFilter(filter: Int) {
        runCatching {
            notificationManager?.setInterruptionFilter(filter)
        }
    }
}

/**
 * Foreground-scoped Do Not Disturb controller for Taka Cam.
 *
 * Guarantees:
 * - Saves the user's previous interruption filter ONLY ONCE per active foreground session
 *   (repeated calls to enableSilenceIfAllowed never overwrite the original filter!).
 * - Automatically restores the exact previous interruption filter on onPause / onStop / onDestroy
 *   or when the user toggles Auto Block Notifications OFF.
 * - Strict no-op when policy access is not granted or when autoBlockEnabled is false.
 */
class DndController(
    private val injectedAdapter: DndPlatformAdapter? = null
) {
    private val stateLock = Any()

    private var isSilencingActive: Boolean = false
    private var previousFilter: Int? = null

    private val _isDndActive = MutableStateFlow(false)
    val isDndActive: StateFlow<Boolean> = _isDndActive.asStateFlow()

    val savedPreviousFilter: Int?
        get() = synchronized(stateLock) { previousFilter }

    fun isPolicyAccessGranted(context: Context): Boolean {
        return resolveAdapter(context).isPolicyAccessGranted()
    }

    fun isPolicyAccessGranted(): Boolean {
        return injectedAdapter?.isPolicyAccessGranted() ?: false
    }

    fun enableSilenceIfAllowed(
        context: Context,
        autoBlockEnabled: Boolean = true
    ): Boolean {
        return enableSilenceIfAllowedInternal(resolveAdapter(context), autoBlockEnabled)
    }

    fun enableSilenceIfAllowed(autoBlockEnabled: Boolean = true): Boolean {
        val adapter = injectedAdapter ?: return false
        return enableSilenceIfAllowedInternal(adapter, autoBlockEnabled)
    }

    fun restorePreviousFilter(context: Context): Boolean {
        return restorePreviousFilterInternal(resolveAdapter(context))
    }

    fun restorePreviousFilter(): Boolean {
        val adapter = injectedAdapter ?: return false
        return restorePreviousFilterInternal(adapter)
    }

    fun openDndAccessSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun resolveAdapter(context: Context): DndPlatformAdapter {
        return injectedAdapter ?: AndroidDndPlatformAdapter(context)
    }

    private fun enableSilenceIfAllowedInternal(
        adapter: DndPlatformAdapter,
        autoBlockEnabled: Boolean
    ): Boolean {
        synchronized(stateLock) {
            if (!autoBlockEnabled || !adapter.isPolicyAccessGranted()) {
                return false
            }
            if (isSilencingActive) {
                // Already active in this foreground session: NEVER overwrite previousFilter!
                _isDndActive.value = true
                return true
            }
            val current = adapter.getCurrentInterruptionFilter()
            previousFilter = current
            adapter.setInterruptionFilter(FILTER_NONE)
            isSilencingActive = true
            _isDndActive.value = true
            return true
        }
    }

    private fun restorePreviousFilterInternal(adapter: DndPlatformAdapter): Boolean {
        synchronized(stateLock) {
            if (!isSilencingActive) {
                return false
            }
            val filterToRestore = previousFilter
            previousFilter = null
            isSilencingActive = false
            _isDndActive.value = false

            if (filterToRestore != null && adapter.isPolicyAccessGranted()) {
                adapter.setInterruptionFilter(filterToRestore)
                return true
            }
            return false
        }
    }

    companion object {
        const val FILTER_NONE = NotificationManager.INTERRUPTION_FILTER_NONE
        const val FILTER_ALL = NotificationManager.INTERRUPTION_FILTER_ALL
        const val FILTER_PRIORITY = NotificationManager.INTERRUPTION_FILTER_PRIORITY
        const val FILTER_ALARMS = NotificationManager.INTERRUPTION_FILTER_ALARMS
    }
}
