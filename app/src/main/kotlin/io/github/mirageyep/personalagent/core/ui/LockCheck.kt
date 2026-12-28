package io.github.mirageyep.personalagent.core.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Asks Android to check who holds the phone. Cupcake learns only the answer. */
interface LockCheck {
    /** Whether the phone has a screen lock: a PIN, a pattern or a password. */
    fun possible(): Boolean

    suspend fun ask(activity: Activity, title: String): LockAnswer
}

sealed interface LockAnswer {
    data object Passed : LockAnswer

    data object Dismissed : LockAnswer

    /** [message] is Android's own text. */
    data class Failed(val message: String) : LockAnswer
}

class AndroidLockCheck
@Inject
constructor(@param:ApplicationContext private val context: Context) : LockCheck {
    override fun possible(): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** A wrong finger is no answer: the prompt says so itself and stays. */
    override suspend fun ask(activity: Activity, title: String): LockAnswer = suspendCancellableCoroutine { waiting ->
        val cancel = CancellationSignal()
        waiting.invokeOnCancellation { cancel.cancel() }

        fun answer(answer: LockAnswer) {
            if (waiting.isActive) waiting.resume(answer)
        }
        BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            .setConfirmationRequired(false)
            .build()
            .authenticate(
                cancel,
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                        answer(LockAnswer.Passed)

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = answer(
                        when (errorCode) {
                            BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                            BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> LockAnswer.Dismissed

                            else -> LockAnswer.Failed(errString.toString())
                        }
                    )
                }
            )
    }
}
