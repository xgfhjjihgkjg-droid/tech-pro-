package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "Auth"

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    preferredDisplayName: String = "",
    onAuthSuccess: (isNewUser: Boolean) -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(context as Activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val result = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                val isNewUser = result.additionalUserInfo?.isNewUser == true
                val cleanPreferred = preferredDisplayName.trim().take(60)
                val firebaseUser = result.user
                if (isNewUser && cleanPreferred.isNotEmpty() && firebaseUser != null) {
                    val profileUpdate = UserProfileChangeRequest.Builder()
                        .setDisplayName(cleanPreferred)
                        .build()
                    runCatching { firebaseUser.updateProfile(profileUpdate).await() }
                }
                onAuthSuccess(isNewUser)
            } else {
                onAuthError("Unexpected credential type returned by Google Sign-In")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed")
        }
    }
}

fun sendPhoneOtp(
    activity: Activity,
    rawPhoneNumber: String,
    resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    preferredDisplayName: String = "",
    linkToCurrentUser: Boolean = false,
    onCodeSent: (verificationId: String, token: PhoneAuthProvider.ForceResendingToken) -> Unit,
    onAutoVerified: (isNewUser: Boolean) -> Unit,
    onError: (String) -> Unit,
    scope: CoroutineScope
) {
    val normalized = ContactSyncHelper.normalizeE164OrDigits(rawPhoneNumber)
    if (!ContactSyncHelper.isValidE164PhoneNumber(normalized)) {
        onError("Enter a valid phone number in international E.164 format (e.g. +15550109999).")
        return
    }
    val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
            completePhoneAuthWithCredential(
                credential = credential,
                preferredDisplayName = preferredDisplayName,
                linkToCurrentUser = linkToCurrentUser,
                onSuccess = onAutoVerified,
                onError = onError,
                scope = scope
            )
        }

        override fun onVerificationFailed(e: FirebaseException) {
            val errorCode = (e as? FirebaseAuthException)?.errorCode.orEmpty()
            val rawMessage = e.message.orEmpty()
            val isProviderDisabled = errorCode == "ERROR_OPERATION_NOT_ALLOWED" ||
                rawMessage.contains("17006") ||
                rawMessage.contains("operation is not allowed", ignoreCase = true) ||
                rawMessage.contains("sign-in provider is disabled", ignoreCase = true)

            if (isProviderDisabled) {
                Log.w(TAG, "Phone OTP provider disabled in Firebase Console ($errorCode)")
            } else {
                Log.w(TAG, "Phone OTP verification failed ($errorCode): $rawMessage")
            }

            val message = when {
                isProviderDisabled ->
                    "SMS sign-in is temporarily unavailable right now. Please continue with Google Sign-In below."
                e is FirebaseAuthInvalidCredentialsException ->
                    "Invalid phone number format. Include your country code (e.g. +15550109999)."
                e is FirebaseTooManyRequestsException ->
                    "Too many SMS OTP requests from this device. Please wait a moment and try again."
                rawMessage.contains("Integrity", ignoreCase = true) ||
                    rawMessage.contains("reCAPTCHA", ignoreCase = true) ||
                    errorCode == "ERROR_MISSING_CLIENT_IDENTIFIER" ||
                    errorCode == "ERROR_APP_NOT_AUTHORIZED" ->
                    "SMS verification could not be completed on this device. Please try again or continue with Google Sign-In."
                e is FirebaseAuthException ->
                    e.localizedMessage ?: "Phone verification error ($errorCode)."
                else ->
                    e.localizedMessage ?: "Unable to send SMS verification code."
            }
            onError(message)
        }

        override fun onCodeSent(
            verificationId: String,
            token: PhoneAuthProvider.ForceResendingToken
        ) {
            onCodeSent(verificationId, token)
        }
    }

    val optionsBuilder = PhoneAuthOptions.newBuilder(Firebase.auth)
        .setPhoneNumber(normalized)
        .setTimeout(60L, TimeUnit.SECONDS)
        .setActivity(activity)
        .setCallbacks(callbacks)
    if (resendToken != null) {
        optionsBuilder.setForceResendingToken(resendToken)
    }
    PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
}

fun verifyPhoneOtpCode(
    verificationId: String,
    smsCode: String,
    preferredDisplayName: String = "",
    linkToCurrentUser: Boolean = false,
    onSuccess: (isNewUser: Boolean) -> Unit,
    onError: (String) -> Unit,
    scope: CoroutineScope
) {
    val cleanCode = smsCode.filter { it.isDigit() }
    if (cleanCode.length !in 4..8) {
        onError("Enter the 6-digit SMS verification code.")
        return
    }
    val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
    completePhoneAuthWithCredential(
        credential = credential,
        preferredDisplayName = preferredDisplayName,
        linkToCurrentUser = linkToCurrentUser,
        onSuccess = onSuccess,
        onError = onError,
        scope = scope
    )
}

private fun completePhoneAuthWithCredential(
    credential: PhoneAuthCredential,
    preferredDisplayName: String,
    linkToCurrentUser: Boolean,
    onSuccess: (isNewUser: Boolean) -> Unit,
    onError: (String) -> Unit,
    scope: CoroutineScope
) {
    scope.launch {
        try {
            val currentUser = Firebase.auth.currentUser
            val result = if (linkToCurrentUser && currentUser != null) {
                currentUser.linkWithCredential(credential).await()
            } else {
                Firebase.auth.signInWithCredential(credential).await()
            }
            val isNewUser = result.additionalUserInfo?.isNewUser == true
            val cleanPreferred = preferredDisplayName.trim().take(60)
            val firebaseUser = result.user
            if (cleanPreferred.isNotEmpty() && firebaseUser != null &&
                (isNewUser || firebaseUser.displayName.isNullOrBlank())
            ) {
                val profileUpdate = UserProfileChangeRequest.Builder()
                    .setDisplayName(cleanPreferred)
                    .build()
                runCatching { firebaseUser.updateProfile(profileUpdate).await() }
            }
            onSuccess(isNewUser)
        } catch (e: Exception) {
            Log.e(TAG, "Phone OTP sign-in/link failed", e)
            val msg = when (e) {
                is FirebaseAuthInvalidCredentialsException ->
                    "Incorrect SMS code. Please check the code and try again."
                else -> e.localizedMessage ?: "Phone authentication failed."
            }
            onError(msg)
        }
    }
}

fun signOutFromToKer(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    beforeSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                beforeSignOut()
            } catch (e: Exception) {
                Log.w(TAG, "Pre-signout presence cleanup failed: ${e.message}")
            }
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
