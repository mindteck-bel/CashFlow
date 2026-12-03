package com.cashflow.feature.authentication

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.PinPolicy
import com.cashflow.core.security.PinValidationFailure
import com.cashflow.core.security.PinValidationResult
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.biometric.BiometricAuthHelper
import com.cashflow.core.security.biometric.BiometricAvailability
import com.cashflow.core.security.biometric.BiometricPromptResult
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.security.hardening.ClipboardSecurityGuard
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.EnvironmentIntegrityReport
import com.cashflow.core.security.vault.BiometricCipherPrepResult
import com.cashflow.core.security.vault.VaultAuthResult
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.time.DispatcherProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Arrays
import javax.inject.Inject

data class OnboardingUiState(
    val environmentReport: EnvironmentIntegrityReport = EnvironmentIntegrityReport(false, emptyList(), null),
    val pinStep: PinCreationStep = PinCreationStep.ENTER_NEW,
    val pinValidationError: String? = null,
    val pinConfigured: Boolean = false,
    val biometricAvailability: BiometricAvailability = BiometricAvailability.UNAVAILABLE,
    val biometricEnrolled: Boolean = false,
    val biometricStatusMessage: String? = null,
    val deviceCredentialAvailable: Boolean = false,
    val deviceCredentialOptIn: Boolean = false,
    val deviceCredentialEnrolled: Boolean = false,
    val isCreatingVault: Boolean = false,
    val vaultCreated: Boolean = false,
    val formattedRecoveryKey: String = "",
    val recoveryGroups: List<String> = emptyList(),
    val verificationGroupIndices: List<Int> = emptyList(),
    val verificationInputs: Map<Int, String> = emptyMap(),
    val dataLossAcknowledged: Boolean = false,
    val clipboardCopiedNotice: Boolean = false,
    val errorMessage: String? = null,
)

enum class PinCreationStep {
    ENTER_NEW,
    CONFIRM_NEW,
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val vaultManager: VaultManager,
    private val biometricAuthHelper: BiometricAuthHelper,
    private val clipboardSecurityGuard: ClipboardSecurityGuard,
    private val environmentIntegrityChecker: EnvironmentIntegrityChecker,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            environmentReport = environmentIntegrityChecker.evaluate(),
            biometricAvailability = biometricAuthHelper.checkStrongBiometricAvailability(),
            deviceCredentialAvailable = biometricAuthHelper.isDeviceCredentialAvailable(),
        ),
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private var stagedPin: CharArray? = null

    fun submitFirstPin(pinChars: CharArray): Boolean {
        val validation = PinPolicy.validate(pinChars)
        return when (validation) {
            PinValidationResult.Valid -> {
                clearStagedPin()
                stagedPin = pinChars.copyOf()
                Arrays.fill(pinChars, '\u0000')
                _uiState.update {
                    it.copy(
                        pinStep = PinCreationStep.CONFIRM_NEW,
                        pinValidationError = null,
                    )
                }
                true
            }
            is PinValidationResult.Invalid -> {
                Arrays.fill(pinChars, '\u0000')
                _uiState.update { it.copy(pinValidationError = validation.reason.toUserMessage()) }
                false
            }
        }
    }

    fun restartPinEntry() {
        clearStagedPin()
        _uiState.update {
            it.copy(
                pinStep = PinCreationStep.ENTER_NEW,
                pinValidationError = null,
            )
        }
    }

    fun confirmPinAndCreateVault(confirmChars: CharArray, onSuccess: () -> Unit) {
        val first = stagedPin
        if (first == null) {
            Arrays.fill(confirmChars, '\u0000')
            _uiState.update {
                it.copy(
                    pinStep = PinCreationStep.ENTER_NEW,
                    pinValidationError = "Please enter your PIN again",
                )
            }
            return
        }
        val matches = first.contentEquals(confirmChars)
        Arrays.fill(confirmChars, '\u0000')
        if (!matches) {
            _uiState.update { it.copy(pinValidationError = "PINs do not match. Try again.") }
            return
        }

        _uiState.update { it.copy(isCreatingVault = true, pinValidationError = null, errorMessage = null) }
        val pinForCreation = first.copyOf()
        clearStagedPin()

        viewModelScope.launch {
            val result = withContext(dispatchers.default) {
                try {
                    vaultManager.createVault(pinForCreation)
                } finally {
                    Arrays.fill(pinForCreation, '\u0000')
                }
            }
            when (result) {
                is AppResult.Success -> {
                    val created = result.value
                    val quizIndices = RecoveryKeyCodec.pickVerificationGroupIndices(count = 2)
                    _uiState.update {
                        it.copy(
                            isCreatingVault = false,
                            pinConfigured = true,
                            vaultCreated = true,
                            formattedRecoveryKey = created.formattedRecoveryKey,
                            recoveryGroups = created.recoveryGroups,
                            verificationGroupIndices = quizIndices,
                            verificationInputs = quizIndices.associateWith { "" },
                        )
                    }
                    onSuccess()
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isCreatingVault = false,
                            pinStep = PinCreationStep.ENTER_NEW,
                            errorMessage = result.error.message,
                        )
                    }
                }
            }
        }
    }

    fun enrollStrongBiometric(activity: FragmentActivity) {
        when (val prep = vaultManager.prepareBiometricEnrollmentCipher()) {
            is BiometricCipherPrepResult.Ready -> {
                biometricAuthHelper.authenticateStrongBiometric(
                    activity = activity,
                    cipher = prep.cipher,
                    title = "Enable Biometric Unlock",
                    subtitle = "Quick unlock for CashFlow",
                    negativeButtonText = "Cancel",
                ) { outcome ->
                    when (outcome) {
                        is BiometricPromptResult.Authenticated -> {
                            viewModelScope.launch {
                                val res = withContext(dispatchers.io) {
                                    vaultManager.completeBiometricEnrollment(outcome.cipher)
                                }
                                when (res) {
                                    is AppResult.Success -> _uiState.update {
                                        it.copy(
                                            biometricEnrolled = true,
                                            biometricStatusMessage = "Fingerprint or face unlock enabled.",
                                            errorMessage = null,
                                        )
                                    }
                                    is AppResult.Failure -> _uiState.update {
                                        it.copy(errorMessage = res.error.message)
                                    }
                                }
                            }
                        }
                        BiometricPromptResult.Cancelled -> Unit
                        BiometricPromptResult.Lockout -> _uiState.update {
                            it.copy(errorMessage = "Biometrics temporarily locked by Android. You can enable it later in Settings.")
                        }
                        is BiometricPromptResult.Error -> _uiState.update {
                            it.copy(errorMessage = outcome.message)
                        }
                    }
                }
            }
            is BiometricCipherPrepResult.Error -> _uiState.update { it.copy(errorMessage = prep.message) }
            BiometricCipherPrepResult.KeyInvalidated,
            BiometricCipherPrepResult.NotEnrolled,
            -> _uiState.update { it.copy(errorMessage = "Unable to set up biometric unlock right now.") }
        }
    }

    fun setDeviceCredentialOptIn(enabled: Boolean, activity: FragmentActivity?) {
        if (!enabled) {
            viewModelScope.launch {
                withContext(dispatchers.io) { vaultManager.disableDeviceCredential() }
                _uiState.update {
                    it.copy(
                        deviceCredentialOptIn = false,
                        deviceCredentialEnrolled = false,
                    )
                }
            }
            return
        }
        if (activity == null) return
        when (val prep = vaultManager.prepareDeviceCredentialEnrollmentCipher()) {
            is BiometricCipherPrepResult.Ready -> {
                biometricAuthHelper.authenticateDeviceCredential(
                    activity = activity,
                    cipher = prep.cipher,
                    title = "Enable Device Credential Fallback",
                    subtitle = "Opt-in fallback using your Android screen lock",
                ) { outcome ->
                    if (outcome is BiometricPromptResult.Authenticated) {
                        viewModelScope.launch {
                            val res = withContext(dispatchers.io) {
                                vaultManager.completeDeviceCredentialEnrollment(outcome.cipher)
                            }
                            if (res is AppResult.Success) {
                                _uiState.update {
                                    it.copy(
                                        deviceCredentialOptIn = true,
                                        deviceCredentialEnrolled = true,
                                        errorMessage = null,
                                    )
                                }
                            } else if (res is AppResult.Failure) {
                                _uiState.update { it.copy(errorMessage = res.error.message) }
                            }
                        }
                    }
                }
            }
            is BiometricCipherPrepResult.Error -> _uiState.update { it.copy(errorMessage = prep.message) }
            else -> Unit
        }
    }

    fun copyRecoveryKeyWithGuard() {
        val code = _uiState.value.formattedRecoveryKey
        if (code.isNotBlank()) {
            clipboardSecurityGuard.copySensitiveRecoveryKey(code)
            _uiState.update { it.copy(clipboardCopiedNotice = true) }
        }
    }

    fun updateVerificationInput(groupIndex: Int, value: String) {
        _uiState.update { state ->
            state.copy(
                verificationInputs = state.verificationInputs + (groupIndex to value.take(RecoveryKeyCodec.GROUP_LENGTH)),
                errorMessage = null,
            )
        }
    }

    fun setDataLossAcknowledged(acknowledged: Boolean) {
        _uiState.update { it.copy(dataLossAcknowledged = acknowledged, errorMessage = null) }
    }

    fun verifyRecoveryKeySetup(): Boolean {
        val state = _uiState.value
        if (!state.dataLossAcknowledged) {
            _uiState.update {
                it.copy(errorMessage = "Confirm you understand permanent data loss if credentials are lost.")
            }
            return false
        }
        val allMatched = state.verificationGroupIndices.all { index ->
            val expected = state.recoveryGroups.getOrNull(index) ?: return@all false
            val typed = RecoveryKeyCodec.normalizeGroup(state.verificationInputs[index].orEmpty())
            typed == expected
        }
        if (!allMatched) {
            _uiState.update {
                it.copy(errorMessage = "One or more verification groups do not match your Recovery Key.")
            }
            return false
        }
        // Clear recovery key string from ViewModel state once verified
        _uiState.update {
            it.copy(
                formattedRecoveryKey = "",
                recoveryGroups = emptyList(),
                verificationInputs = emptyMap(),
                errorMessage = null,
            )
        }
        return true
    }

    private fun clearStagedPin() {
        stagedPin?.let { Arrays.fill(it, '\u0000') }
        stagedPin = null
    }

    override fun onCleared() {
        super.onCleared()
        clearStagedPin()
    }
}

data class VaultLockUiState(
    val isBusy: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricAvailable: Boolean = false,
    /** Retained for vault status parity; phone screen-lock unlock is no longer offered in UI. */
    val deviceCredentialEnabled: Boolean = false,
    /** True after the one-shot auto biometric offer (or a manual prompt) so cancel does not re-open. */
    val biometricAutoOfferConsumed: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutRemainingSeconds: Long = 0L,
    val tamperDetected: Boolean = false,
    val keyInvalidatedBanner: String? = null,
    val keystoreCorruptedBanner: String? = null,
    val errorMessage: String? = null,
    val environmentReport: EnvironmentIntegrityReport = EnvironmentIntegrityReport(false, emptyList(), null),
    val showRecoveryReset: Boolean = false,
    val recoveryResetError: String? = null,
)

@HiltViewModel
class VaultLockViewModel @Inject constructor(
    private val vaultManager: VaultManager,
    private val vaultSessionManager: VaultSessionManager,
    private val biometricAuthHelper: BiometricAuthHelper,
    private val environmentIntegrityChecker: EnvironmentIntegrityChecker,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(VaultLockUiState())
    val uiState: StateFlow<VaultLockUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        val status = vaultManager.getVaultStatus()
        val bioAvailable = biometricAuthHelper.checkStrongBiometricAvailability() == BiometricAvailability.AVAILABLE
        val envReport = environmentIntegrityChecker.evaluate()
        _uiState.update {
            it.copy(
                biometricEnabled = status.biometricEnabled,
                biometricAvailable = bioAvailable,
                deviceCredentialEnabled = status.deviceCredentialEnabled,
                failedAttempts = status.failedAttempts,
                lockoutRemainingSeconds = status.lockoutRemainingSeconds,
                tamperDetected = status.tamperDetected,
                environmentReport = envReport,
                // Clear stale "Incorrect PIN (attempt N)" after a successful unlock reset the counter.
                errorMessage = if (status.failedAttempts == 0 && status.lockoutRemainingSeconds == 0L) {
                    null
                } else {
                    it.errorMessage
                },
            )
        }
        if (status.lockoutRemainingSeconds > 0L) {
            startLockoutCountdown(status.lockoutRemainingSeconds)
        }
    }

    fun unlockWithPin(pinChars: CharArray) {
        if (_uiState.value.isBusy || _uiState.value.lockoutRemainingSeconds > 0L) {
            Arrays.fill(pinChars, '\u0000')
            return
        }
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        val pinCopy = pinChars.copyOf()
        Arrays.fill(pinChars, '\u0000')

        viewModelScope.launch {
            val result = withContext(dispatchers.default) {
                try {
                    vaultManager.unlockWithPin(pinCopy)
                } finally {
                    Arrays.fill(pinCopy, '\u0000')
                }
            }
            when (result) {
                VaultAuthResult.Unlocked -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            failedAttempts = 0,
                            lockoutRemainingSeconds = 0L,
                            errorMessage = null,
                            keyInvalidatedBanner = null,
                            keystoreCorruptedBanner = null,
                        )
                    }
                }
                is VaultAuthResult.InvalidCredentials -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            failedAttempts = result.failedAttempts,
                            lockoutRemainingSeconds = result.lockoutRemainingSeconds,
                            errorMessage = if (result.lockoutRemainingSeconds > 0L) {
                                "Too many incorrect attempts. Try again in ${result.lockoutRemainingSeconds}s."
                            } else {
                                "Incorrect PIN (attempt ${result.failedAttempts})."
                            },
                        )
                    }
                    if (result.lockoutRemainingSeconds > 0L) {
                        startLockoutCountdown(result.lockoutRemainingSeconds)
                    }
                }
                is VaultAuthResult.LockedOut -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            lockoutRemainingSeconds = result.remainingSeconds,
                            tamperDetected = result.tamperDetected,
                            errorMessage = if (result.tamperDetected) {
                                "Vault security state integrity check failed. Lockout active (${result.remainingSeconds}s)."
                            } else {
                                "Vault temporarily locked. Wait ${result.remainingSeconds}s."
                            },
                        )
                    }
                    startLockoutCountdown(result.remainingSeconds)
                }
                VaultAuthResult.KeystoreCorruptedUseRecovery -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            keystoreCorruptedBanner = "Device security key needs a quick reset. Use your Recovery Key below to restore access safely.",
                            showRecoveryReset = true,
                        )
                    }
                }
                VaultAuthResult.BiometricKeyInvalidated -> refreshStatus()
                is VaultAuthResult.Error -> _uiState.update {
                    it.copy(isBusy = false, errorMessage = result.message)
                }
            }
        }
    }

    fun launchStrongBiometricUnlock(activity: FragmentActivity, fromAutoOffer: Boolean = false) {
        if (_uiState.value.isBusy || _uiState.value.lockoutRemainingSeconds > 0L) return
        if (fromAutoOffer && _uiState.value.biometricAutoOfferConsumed) return
        _uiState.update { it.copy(biometricAutoOfferConsumed = true) }
        viewModelScope.launch {
            val prep = withContext(dispatchers.io) { vaultManager.prepareBiometricUnlockCipher() }
            when (prep) {
                is BiometricCipherPrepResult.Ready -> {
                    biometricAuthHelper.authenticateStrongBiometric(
                        activity = activity,
                        cipher = prep.cipher,
                        title = "Unlock CashFlow",
                        subtitle = "Verify with fingerprint or face unlock",
                        negativeButtonText = "Use 6-digit mPIN",
                    ) { outcome ->
                        when (outcome) {
                            is BiometricPromptResult.Authenticated -> {
                                viewModelScope.launch {
                                    val res = withContext(dispatchers.io) {
                                        vaultManager.unlockWithBiometric(outcome.cipher)
                                    }
                                    when (res) {
                                        VaultAuthResult.Unlocked -> {
                                            _uiState.update {
                                                it.copy(
                                                    isBusy = false,
                                                    failedAttempts = 0,
                                                    lockoutRemainingSeconds = 0L,
                                                    errorMessage = null,
                                                    keyInvalidatedBanner = null,
                                                    keystoreCorruptedBanner = null,
                                                )
                                            }
                                        }
                                        VaultAuthResult.BiometricKeyInvalidated -> {
                                            _uiState.update {
                                                it.copy(
                                                    biometricEnabled = false,
                                                    keyInvalidatedBanner = "Fingerprints or face data changed on this phone. Enter your 6-digit mPIN to turn biometric unlock back on.",
                                                )
                                            }
                                        }
                                        is VaultAuthResult.Error -> {
                                            _uiState.update { it.copy(errorMessage = res.message) }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                            // Cancel / negative button: stay on mPIN; do not re-open biometric.
                            BiometricPromptResult.Cancelled -> Unit
                            BiometricPromptResult.Lockout -> _uiState.update {
                                it.copy(errorMessage = "Biometrics temporarily paused by Android. Use your 6-digit mPIN.")
                            }
                            is BiometricPromptResult.Error -> _uiState.update {
                                it.copy(errorMessage = outcome.message)
                            }
                        }
                    }
                }
                BiometricCipherPrepResult.KeyInvalidated -> {
                    _uiState.update {
                        it.copy(
                            biometricEnabled = false,
                            keyInvalidatedBanner = "Fingerprints or face data changed on this phone. Enter your 6-digit mPIN to turn biometric unlock back on.",
                        )
                    }
                }
                BiometricCipherPrepResult.NotEnrolled -> refreshStatus()
                is BiometricCipherPrepResult.Error -> _uiState.update { it.copy(errorMessage = prep.message) }
            }
        }
    }

    fun toggleRecoveryReset(show: Boolean) {
        _uiState.update { it.copy(showRecoveryReset = show, recoveryResetError = null) }
    }

    fun resetPinWithRecoveryKey(recoveryKeyInput: String, newPinChars: CharArray, confirmPinChars: CharArray) {
        val matches = newPinChars.contentEquals(confirmPinChars)
        Arrays.fill(confirmPinChars, '\u0000')
        if (!matches) {
            Arrays.fill(newPinChars, '\u0000')
            _uiState.update { it.copy(recoveryResetError = "New PIN confirmation does not match.") }
            return
        }
        val newPinCopy = newPinChars.copyOf()
        Arrays.fill(newPinChars, '\u0000')

        _uiState.update { it.copy(isBusy = true, recoveryResetError = null) }
        viewModelScope.launch {
            val result = withContext(dispatchers.default) {
                try {
                    vaultManager.resetPinWithRecoveryKey(recoveryKeyInput, newPinCopy)
                } finally {
                    Arrays.fill(newPinCopy, '\u0000')
                }
            }
            when (result) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        isBusy = false,
                        showRecoveryReset = false,
                        recoveryResetError = null,
                        keystoreCorruptedBanner = null,
                    )
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(
                        isBusy = false,
                        recoveryResetError = result.error.message,
                    )
                }
            }
        }
    }

    fun lockVault() {
        vaultSessionManager.lock("MANUAL")
    }

    private fun startLockoutCountdown(initialSeconds: Long) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = initialSeconds
            while (remaining > 0L) {
                _uiState.update { it.copy(lockoutRemainingSeconds = remaining) }
                delay(1_000L)
                remaining -= 1L
            }
            _uiState.update { it.copy(lockoutRemainingSeconds = 0L, errorMessage = null) }
        }
    }
}

@HiltViewModel
class ReauthViewModel @Inject constructor(
    private val vaultManager: VaultManager,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {

    private val _isVerifying = MutableStateFlow(false)
    val isVerifying: StateFlow<Boolean> = _isVerifying.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun verifyPin(pinChars: CharArray, onAuthenticated: () -> Unit) {
        val copy = pinChars.copyOf()
        Arrays.fill(pinChars, '\u0000')
        _isVerifying.value = true
        _errorMessage.value = null

        viewModelScope.launch {
            val res = withContext(dispatchers.default) {
                try {
                    vaultManager.verifyPinForReauth(copy)
                } finally {
                    Arrays.fill(copy, '\u0000')
                }
            }
            _isVerifying.value = false
            when (res) {
                VaultAuthResult.Unlocked -> onAuthenticated()
                is VaultAuthResult.InvalidCredentials -> {
                    _errorMessage.value = if (res.lockoutRemainingSeconds > 0L) {
                        "Locked out for ${res.lockoutRemainingSeconds}s after too many failed attempts."
                    } else {
                        "Incorrect PIN."
                    }
                }
                is VaultAuthResult.LockedOut -> {
                    _errorMessage.value = "Locked out for ${res.remainingSeconds}s."
                }
                is VaultAuthResult.Error -> _errorMessage.value = res.message
                else -> _errorMessage.value = "Re-authentication failed."
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }
}

private fun PinValidationFailure.toUserMessage(): String = when (this) {
    PinValidationFailure.TOO_SHORT -> "Enter all ${PinPolicy.MPIN_LENGTH} digits."
    PinValidationFailure.TOO_LONG -> "Must be at most ${PinPolicy.MAX_LENGTH} characters."
    PinValidationFailure.BLANK_OR_WHITESPACE_ONLY -> "Cannot be blank."
    PinValidationFailure.ALL_CHARACTERS_IDENTICAL -> "Avoid repeating the same digit."
    PinValidationFailure.SIMPLE_NUMERIC_SEQUENCE -> "Avoid simple sequences like 123456."
}
