package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object GoogleAuthHelper {
  private const val TAG = "SalarySaathiAuth"
  private val credentialErrorCodeRegex = Regex("\\b(10|16)\\b")

  internal fun isCredentialLookupFailure(message: String?): Boolean {
    val msg = message.orEmpty()
    return msg.contains("cannot find", ignoreCase = true) ||
      msg.contains("reauth", ignoreCase = true) ||
      msg.contains("developer console", ignoreCase = true) ||
      msg.contains("not configured", ignoreCase = true) ||
      msg.contains("calling package", ignoreCase = true) ||
      credentialErrorCodeRegex.containsMatchIn(msg)
  }

  private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

  fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope,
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
        val activity = context.findActivity() ?: context
        val result = credentialManager.getCredential(activity, request)
        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          Firebase.auth.signInWithCredential(authCredential).await()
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
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {},
  ) {
    val clientId = try {
      context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
      onAuthError(context.getString(R.string.home_auth_error_missing_client_id))
      return
    }
    val activity = context.findActivity()
    if (activity == null) {
      onAuthError(context.getString(R.string.home_auth_error_no_activity))
      return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
      .addCredentialOption(signInOption)
      .build()

    suspend fun requestWithGoogleIdFallback() = credentialManager.getCredential(
      activity,
      GetCredentialRequest.Builder()
        .addCredentialOption(
          GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .setServerClientId(clientId)
            .build()
        )
        .build(),
    )

    scope.launch {
      try {
        val result = try {
          credentialManager.getCredential(activity, primaryRequest)
        } catch (primaryError: NoCredentialException) {
          Log.w(TAG, "Primary Sign-In with Google had no credential, trying GoogleId fallback", primaryError)
          requestWithGoogleIdFallback()
        } catch (primaryUnsupported: GetCredentialUnsupportedException) {
          Log.w(TAG, "Primary Sign-In option unsupported, trying GoogleId fallback", primaryUnsupported)
          requestWithGoogleIdFallback()
        } catch (primaryCancelled: GetCredentialCancellationException) {
          if (isCredentialLookupFailure(primaryCancelled.message)) {
            Log.w(TAG, "Primary Sign-In hit credential lookup failure (${primaryCancelled.message}), trying GoogleId fallback", primaryCancelled)
            requestWithGoogleIdFallback()
          } else {
            throw primaryCancelled
          }
        }

        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          Firebase.auth.signInWithCredential(authCredential).await()
          onAuthSuccess()
        } else {
          onAuthError(context.getString(R.string.home_auth_error_unexpected_credential))
        }
      } catch (e: GetCredentialCancellationException) {
        Log.w(TAG, "Google Sign-In flow cancelled or failed lookup: ${e.message}", e)
        if (isCredentialLookupFailure(e.message)) {
          onAuthError(context.getString(R.string.home_auth_error_credential_lookup))
        } else {
          onAuthCancelled()
        }
      } catch (e: NoCredentialException) {
        Log.w(TAG, "No Google credentials on device", e)
        onAuthError(context.getString(R.string.home_auth_error_no_account))
      } catch (e: GetCredentialProviderConfigurationException) {
        Log.e(TAG, "Credential provider missing or outdated Play Services", e)
        onAuthError(context.getString(R.string.home_auth_error_provider_unavailable))
      } catch (e: GetCredentialUnsupportedException) {
        Log.e(TAG, "Credential Manager unsupported on device", e)
        onAuthError(context.getString(R.string.home_auth_error_unsupported))
      } catch (e: GetCredentialException) {
        Log.e(TAG, "Google Sign-In GetCredentialException", e)
        onAuthError(e.localizedMessage ?: context.getString(R.string.home_auth_error_generic))
      } catch (e: Exception) {
        Log.e(TAG, "Google Sign-In failed", e)
        onAuthError(e.localizedMessage ?: context.getString(R.string.home_auth_error_generic))
      }
    }
  }

  fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {},
  ) {
    scope.launch {
      withContext(NonCancellable) {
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
}
