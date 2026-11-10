package app.word.core.cloud

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import app.word.core.data.cloud.GoogleSignIn
import app.word.core.data.cloud.GoogleSignInResult
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google sign-in through Android's Credential Manager. It needs the Firebase project's *web* client ID, which the
 * google-services plugin turns into the string resource `default_web_client_id` once the app's SHA-1 is registered and
 * a fresh google-services.json is added. The resource is looked up by name so the app builds and runs without it, and
 * reports [GoogleSignInResult.NotSetUp] instead.
 */
@Singleton
class CredentialManagerGoogleSignIn @Inject constructor(@ApplicationContext private val appContext: Context) : GoogleSignIn {

    private fun webClientId(): String? {
        val id = appContext.resources.getIdentifier("default_web_client_id", "string", appContext.packageName)
        return if (id == 0) null else appContext.getString(id).takeIf { it.isNotBlank() }
    }

    override suspend fun requestIdToken(context: Context): GoogleSignInResult {
        val serverClientId = webClientId() ?: return GoogleSignInResult.NotSetUp
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(serverClientId)
            // Offer every Google account on the phone, not only ones that signed in to this app before.
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(context).getCredential(context, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleSignInResult.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                GoogleSignInResult.Failed("Google returned something unexpected")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.Failed("No Google account is set up on this phone")
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Failed(e.message ?: "Google sign-in did not finish")
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Failed("Google sent a sign-in token that could not be read")
        }
    }

    override suspend fun clear() {
        try {
            CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort: the account chooser may simply not forget the last choice.
        }
    }
}
