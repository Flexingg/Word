package app.word.core.cloud

import android.content.Context
import app.word.core.data.cloud.AuthProblem
import app.word.core.data.cloud.AuthResult
import app.word.core.data.cloud.AuthState
import app.word.core.data.cloud.CloudAuth
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Email-and-password accounts on Firebase Auth. If the build has no Firebase project ([FirebaseApp] is not initialised
 * because there is no google-services.json), the state is [AuthState.NotConfigured] and no Firebase call is made.
 */
@Singleton
class FirebaseCloudAuth @Inject constructor(@ApplicationContext private val context: Context) : CloudAuth {
    private val configured: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()
    private val refreshes = MutableStateFlow(0)

    override val state: Flow<AuthState> = flow {
        if (!configured) {
            emit(AuthState.NotConfigured)
            return@flow
        }
        val changes = callbackFlow {
            val auth = FirebaseAuth.getInstance()
            // The listener is called straight away with the current user, then on every sign-in and sign-out.
            val listener = FirebaseAuth.AuthStateListener { trySend(Unit) }
            auth.addAuthStateListener(listener)
            awaitClose { auth.removeAuthStateListener(listener) }
        }
        emitAll(changes.combine(refreshes) { _, _ -> currentState() })
    }.distinctUntilChanged()

    private fun currentState(): AuthState {
        val user = FirebaseAuth.getInstance().currentUser ?: return AuthState.SignedOut
        return AuthState.SignedIn(user.uid, user.email, user.isEmailVerified)
    }

    override suspend fun signIn(email: String, password: String): AuthResult =
        attempt { FirebaseAuth.getInstance().signInWithEmailAndPassword(email.trim(), password).await() }

    override suspend fun signUp(email: String, password: String): AuthResult = attempt {
        val auth = FirebaseAuth.getInstance()
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
        // A confirmation email is a courtesy, not a condition: the account exists even if it cannot be sent.
        runCatching { auth.currentUser?.sendEmailVerification()?.await() }
    }

    override suspend fun signInWithGoogle(idToken: String): AuthResult = attempt {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        FirebaseAuth.getInstance().signInWithCredential(credential).await()
    }

    override suspend fun sendPasswordReset(email: String): AuthResult =
        attempt { FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim()).await() }

    override suspend fun sendVerificationEmail(): AuthResult =
        attempt { FirebaseAuth.getInstance().currentUser?.sendEmailVerification()?.await() }

    override suspend fun refresh() {
        if (!configured) return
        try {
            FirebaseAuth.getInstance().currentUser?.reload()?.await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or similar: the state simply stays as it was.
        }
        refreshes.update { it + 1 }
    }

    override fun signOut() {
        if (configured) FirebaseAuth.getInstance().signOut()
    }

    override suspend fun deleteAccount(): AuthResult =
        attempt { FirebaseAuth.getInstance().currentUser?.delete()?.await() }

    private suspend fun attempt(block: suspend () -> Unit): AuthResult {
        if (!configured) return AuthResult.Failed(AuthProblem.NOT_CONFIGURED)
        return try {
            block()
            AuthResult.Ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AuthResult.Failed(
                AuthErrors.problemFor(
                    errorCode = (e as? FirebaseAuthException)?.errorCode,
                    network = e is FirebaseNetworkException,
                    tooManyRequests = e is FirebaseTooManyRequestsException,
                ),
            )
        }
    }
}
