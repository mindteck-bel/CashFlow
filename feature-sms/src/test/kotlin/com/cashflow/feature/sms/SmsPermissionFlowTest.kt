package com.cashflow.feature.sms

import android.Manifest
import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.sms.SmsPermissionGuidanceState
import com.cashflow.core.ui.permissions.SmsPermissionAndroidHelper
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmsPermissionFlowTest {

    private lateinit var app: Application
    private lateinit var db: CashFlowDatabase
    private lateinit var smsRepo: RoomSmsAuditRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).denyPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
        )
        db = Room.inMemoryDatabaseBuilder(app, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        smsRepo = RoomSmsAuditRepository { db }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `App Info settings intent targets ACTION_APPLICATION_DETAILS_SETTINGS with exact package URI`() {
        val intent = SmsPermissionAndroidHelper.buildAppDetailsSettingsIntent("com.cashflow.app")
        assertThat(intent.action).isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        assertThat(intent.data).isEqualTo(Uri.parse("package:com.cashflow.app"))
        assertThat(SmsPermissionAndroidHelper.REQUIRED_PERMISSIONS.toList())
            .containsExactly(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
    }

    @Test
    fun `SmsHistoryViewModel detects Android 13 plus restricted settings block and re-checks on resume`(): Unit =
        runBlocking {
            val vm = SmsHistoryViewModel(appContext = app, smsAuditRepository = smsRepo)
            val collectorJob = launch { vm.uiState.collect {} }
            try {
                awaitCondition { !vm.uiState.value.permissionStatus.fullyEnabled }
                assertThat(vm.uiState.value.permissionUiState.guidanceState)
                    .isEqualTo(SmsPermissionGuidanceState.NOT_GRANTED)

                // Simulate runtime permission request returning immediately with both SMS permissions denied
                vm.onPermissionRequestLaunched(nowElapsedMs = 1_000L, shouldShowRationaleBefore = false)
                vm.onPermissionRequestResult(
                    shouldShowRationaleAfter = false,
                    nowElapsedMs = 1_040L,
                    sdkInt = 35,
                )
                awaitCondition {
                    vm.uiState.value.permissionUiState.guidanceState ==
                        SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED
                }
                assertThat(vm.uiState.value.permissionUiState.showRestrictedSettingsCard).isTrue()

                // User opens App Info, enables "Allow restricted settings", and returns before granting SMS
                vm.onOpenedAppSettings()
                vm.onLifecycleResume()
                awaitCondition {
                    vm.uiState.value.permissionUiState.guidanceState ==
                        SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT
                }
                assertThat(vm.uiState.value.permissionUiState.returnedFromSettingsStillDenied).isTrue()

                // User grants RECEIVE_SMS and READ_SMS via runtime dialog or App Info and resumes
                shadowOf(app).grantPermissions(
                    Manifest.permission.RECEIVE_SMS,
                    Manifest.permission.READ_SMS,
                )
                vm.onLifecycleResume()
                awaitCondition { vm.uiState.value.permissionStatus.fullyEnabled }
                assertThat(vm.uiState.value.permissionUiState.guidanceState)
                    .isEqualTo(SmsPermissionGuidanceState.GRANTED)
                assertThat(vm.uiState.value.permissionUiState.showRestrictedSettingsCard).isFalse()
            } finally {
                collectorJob.cancel()
                vm.viewModelScope.cancel()
            }
        }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(5_000L) {
            while (!predicate()) {
                delay(20L)
            }
        }
    }
}
