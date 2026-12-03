package app.word.play

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import app.word.core.sync.SignInResult
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sign in with Google through Credential Manager (`GetSignInWithGoogleOption`), exchanged for a Firebase credential:
 * `GoogleAuthProvider.getCredential(idToken)` -> `signInWithCredential`. No deprecated GoogleSignInClient.
 */
@Singleton
internal class PlayAccountManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : AccountManager {
    override val isAvailable = true
    private val _account = MutableStateFlow<Account?>(null)
    override val account: StateFlow<Account?> = _account

    private var listener: FirebaseAuth.AuthStateListener? = null

    /** Starts mirroring Firebase's auth state into [account]; [onChange] runs on every change (also the first). */
    fun attach(onChange: (Account?) -> Unit) {
        val l = FirebaseAuth.AuthStateListener { auth ->
            val acc = auth.currentUser?.toAccount()
            _account.value = acc
            onChange(acc)
        }
        listener = l
        PlayFirebase.auth.addAuthStateListener(l)
    }

    override suspend fun signInWithGoogle(activityContext: Context): SignInResult = withContext(Dispatchers.Main) {
        try {
            PlayFirebase.init(context)
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(GetSignInWithGoogleOption.Builder(FirebaseConfig.WEB_CLIENT_ID).build())
                .build()
            val result = CredentialManager.create(activityContext).getCredential(activityContext, request)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                PlayFirebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
                SignInResult.Success
            } else {
                SignInResult.Failed("Unexpected credential type")
            }
        } catch (e: GetCredentialCancellationException) {
            SignInResult.Cancelled
        } catch (e: GetCredentialException) {
            SignInResult.Failed(e.message ?: "Sign-in failed")
        } catch (e: Exception) {
            SignInResult.Failed(e.message ?: "Sign-in failed")
        }
    }

    override suspend fun signOut() {
        withContext(Dispatchers.IO) { PlayFirebase.init(context); PlayFirebase.auth.signOut() }
        runCatching {
            CredentialManager.create(context).clearCredentialState(androidx.credentials.ClearCredentialStateRequest())
        }
    }

    private fun FirebaseUser.toAccount() = Account(uid, displayName, email, photoUrl?.toString())
}
