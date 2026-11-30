package us.webmy.core.internal.biometrics

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import us.webmy.core.biometrics.BiometricsService
import us.webmy.core.util.ActivityProvider

internal class RealBiometricsService(
    activityProvider: ActivityProvider,
    private val authenticationSession: AuthenticationSession,
) : BiometricsService {

    private val authenticator = BiometricPromptAuthenticator(activityProvider)

    /** One prompt at a time: a second call waits for the first one to finish. */
    private val authMutex = Mutex()

    override suspend fun performSessionAuthentication(): Result<Unit> = authMutex.withLock {
        if (authenticationSession.isAuthenticated()) return@withLock Result.success(Unit)
        authenticator.authenticate().onSuccess { authenticationSession.markAuthenticated() }
    }

    override suspend fun performOneTimeAuthentication(): Result<Unit> = authMutex.withLock {
        authenticator.authenticate()
    }
}
