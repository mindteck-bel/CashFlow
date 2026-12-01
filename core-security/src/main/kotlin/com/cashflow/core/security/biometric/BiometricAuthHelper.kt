package com.cashflow.core.security.biometric

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

enum class BiometricAvailability {
    AVAILABLE,
    NONE_ENROLLED,
    UNAVAILABLE,
}

sealed interface BiometricPromptResult {
    data class Authenticated(val cipher: Cipher) : BiometricPromptResult
    data object Cancelled : BiometricPromptResult
    data object Lockout : BiometricPromptResult
    data class Error(val errorCode: Int, val message: String) : BiometricPromptResult
}

/**
 * Wraps AndroidX [BiometricPrompt] with mandatory [BiometricPrompt.CryptoObject] cipher
 * binding for `BIOMETRIC_STRONG` (Slot 2) and optional opt-in Device Credential (Slot 3).
 */
@Singleton
class BiometricAuthHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun checkStrongBiometricAvailability(): BiometricAvailability {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }
    }

    fun isDeviceCredentialAvailable(): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticateStrongBiometric(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String,
        negativeButtonText: String = "Use CashFlow PIN",
        onResult: (BiometricPromptResult) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authCipher = result.cryptoObject?.cipher
                    if (authCipher != null) {
                        onResult(BiometricPromptResult.Authenticated(authCipher))
                    } else {
                        onResult(
                            BiometricPromptResult.Error(
                                BiometricPrompt.ERROR_UNABLE_TO_PROCESS,
                                "Biometric CryptoObject missing",
                            ),
                        )
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_CANCELED,
                        -> onResult(BiometricPromptResult.Cancelled)
                        BiometricPrompt.ERROR_LOCKOUT,
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
                        -> onResult(BiometricPromptResult.Lockout)
                        else -> onResult(BiometricPromptResult.Error(errorCode, errString.toString()))
                    }
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(true)
            .build()

        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }

    fun authenticateDeviceCredential(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String,
        onResult: (BiometricPromptResult) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authCipher = result.cryptoObject?.cipher
                    if (authCipher != null) {
                        onResult(BiometricPromptResult.Authenticated(authCipher))
                    } else {
                        onResult(
                            BiometricPromptResult.Error(
                                BiometricPrompt.ERROR_UNABLE_TO_PROCESS,
                                "Device credential CryptoObject missing",
                            ),
                        )
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_CANCELED,
                        -> onResult(BiometricPromptResult.Cancelled)
                        else -> onResult(BiometricPromptResult.Error(errorCode, errString.toString()))
                    }
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()

        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }
}
