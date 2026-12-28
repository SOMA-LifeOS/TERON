@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.UIKit.UIViewController
import kotlin.time.Clock

/** One session per app process so a pop/reopen cannot race token rotation or logout. */
class IosSomaAccount(platform: SomaDevelopmentPlatform, environmentId: String, proofEnabled: Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bridge = SomaDevelopmentBridge(SomaEnvironment.fromBuild(environmentId, proofEnabled), platform)
    private val controller = bridge.controller { Clock.System.now().epochSeconds }

    fun makeViewController(): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                SomaDevelopmentScreen(controller, bridge, scope)
            }
        }
    }
}

class IosTeronAccount(private val platform: SomaDevelopmentPlatform, project: String, installation: String) {
    private val base = "https://$project.supabase.co"
    private val transport = object : SomaHttpTransport {
        override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse =
            kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                platform.request(base, method, path, bearer, jsonBody, object : SomaDevelopmentReply {
                    override fun complete(response: SomaHttpResponse?) {
                        if (!continuation.isActive) return
                        if (response == null) continuation.resumeWith(Result.failure(SomaNetworkException()))
                        else continuation.resumeWith(Result.success(response))
                    }
                })
            }
    }
    internal val account = TeronAccount(transport, installation)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun makeViewController(close: () -> Unit): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            TeronLoginScreen(account, close) { onBack ->
                androidx.compose.ui.backhandler.BackHandler(onBack = onBack)
            }
        }
    }
}
