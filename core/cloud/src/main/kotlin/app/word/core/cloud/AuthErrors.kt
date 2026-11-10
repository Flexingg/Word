package app.word.core.cloud

import app.word.core.data.cloud.AuthProblem

/** Maps Firebase Auth's error codes to something the Account screen can explain. */
object AuthErrors {
    /**
     * [errorCode] is `FirebaseAuthException.errorCode` (such as `ERROR_WRONG_PASSWORD`), or null for other exceptions;
     * [network] is true for a connection failure.
     */
    fun problemFor(errorCode: String?, network: Boolean = false, tooManyRequests: Boolean = false): AuthProblem = when {
        network || errorCode == "ERROR_NETWORK_REQUEST_FAILED" -> AuthProblem.NETWORK
        tooManyRequests || errorCode == "ERROR_TOO_MANY_REQUESTS" -> AuthProblem.TOO_MANY_ATTEMPTS
        else -> when (errorCode) {
            "ERROR_INVALID_EMAIL", "ERROR_MISSING_EMAIL" -> AuthProblem.INVALID_EMAIL
            // Newer projects report a bad email or password as one generic error, so people cannot probe for accounts.
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS" -> AuthProblem.WRONG_CREDENTIALS
            "ERROR_USER_NOT_FOUND" -> AuthProblem.NO_ACCOUNT
            "ERROR_EMAIL_ALREADY_IN_USE" -> AuthProblem.EMAIL_IN_USE
            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" -> AuthProblem.USE_OTHER_SIGN_IN
            "ERROR_WEAK_PASSWORD" -> AuthProblem.WEAK_PASSWORD
            "ERROR_REQUIRES_RECENT_LOGIN" -> AuthProblem.NEEDS_RECENT_SIGN_IN
            "ERROR_OPERATION_NOT_ALLOWED" -> AuthProblem.NOT_CONFIGURED
            else -> AuthProblem.OTHER
        }
    }
}
