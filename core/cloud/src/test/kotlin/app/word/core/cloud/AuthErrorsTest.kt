package app.word.core.cloud

import app.word.core.data.cloud.AuthProblem
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthErrorsTest {
    @Test fun knownCodes() {
        assertEquals(AuthProblem.INVALID_EMAIL, AuthErrors.problemFor("ERROR_INVALID_EMAIL"))
        assertEquals(AuthProblem.WRONG_CREDENTIALS, AuthErrors.problemFor("ERROR_WRONG_PASSWORD"))
        assertEquals(AuthProblem.WRONG_CREDENTIALS, AuthErrors.problemFor("ERROR_INVALID_CREDENTIAL"))
        assertEquals(AuthProblem.WRONG_CREDENTIALS, AuthErrors.problemFor("ERROR_INVALID_LOGIN_CREDENTIALS"))
        assertEquals(AuthProblem.NO_ACCOUNT, AuthErrors.problemFor("ERROR_USER_NOT_FOUND"))
        assertEquals(AuthProblem.EMAIL_IN_USE, AuthErrors.problemFor("ERROR_EMAIL_ALREADY_IN_USE"))
        assertEquals(AuthProblem.WEAK_PASSWORD, AuthErrors.problemFor("ERROR_WEAK_PASSWORD"))
        assertEquals(AuthProblem.USE_OTHER_SIGN_IN, AuthErrors.problemFor("ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"))
        assertEquals(AuthProblem.NEEDS_RECENT_SIGN_IN, AuthErrors.problemFor("ERROR_REQUIRES_RECENT_LOGIN"))
        assertEquals(AuthProblem.TOO_MANY_ATTEMPTS, AuthErrors.problemFor("ERROR_TOO_MANY_REQUESTS"))
        assertEquals(AuthProblem.NOT_CONFIGURED, AuthErrors.problemFor("ERROR_OPERATION_NOT_ALLOWED"))
    }

    @Test fun networkAndRateLimitCanComeFromTheExceptionTypeAlone() {
        assertEquals(AuthProblem.NETWORK, AuthErrors.problemFor(null, network = true))
        assertEquals(AuthProblem.NETWORK, AuthErrors.problemFor("ERROR_NETWORK_REQUEST_FAILED"))
        assertEquals(AuthProblem.TOO_MANY_ATTEMPTS, AuthErrors.problemFor(null, tooManyRequests = true))
    }

    @Test fun anythingElseIsOther() {
        assertEquals(AuthProblem.OTHER, AuthErrors.problemFor(null))
        assertEquals(AuthProblem.OTHER, AuthErrors.problemFor("ERROR_SOMETHING_NEW"))
    }
}
