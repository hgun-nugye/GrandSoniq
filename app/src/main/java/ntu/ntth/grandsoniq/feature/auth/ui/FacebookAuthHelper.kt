package ntu.ntth.grandsoniq.feature.auth.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.facebook.CallbackManager
import com.facebook.FacebookCallback
import com.facebook.FacebookException
import com.facebook.FacebookSdk
import com.facebook.login.LoginManager
import com.facebook.login.LoginResult
import ntu.ntth.grandsoniq.R

private const val PLACEHOLDER_APP_ID = "YOUR_FACEBOOK_APP_ID"
private const val PLACEHOLDER_CLIENT_TOKEN = "YOUR_FACEBOOK_CLIENT_TOKEN"

@Composable
fun rememberFacebookLoginLauncher(
    onStart: () -> Unit,
    onTokenReceived: (String) -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val registryOwner = LocalActivityResultRegistryOwner.current ?: context.findRegistryOwner()

    val appId = stringResource(R.string.facebook_app_id).trim()
    val clientToken = stringResource(R.string.facebook_client_token).trim()
    val isConfigured = appId.isNotBlank() &&
        appId != PLACEHOLDER_APP_ID &&
        clientToken.isNotBlank() &&
        clientToken != PLACEHOLDER_CLIENT_TOKEN

    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnToken by rememberUpdatedState(onTokenReceived)
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnError by rememberUpdatedState(onError)

    val callbackManager = remember { CallbackManager.Factory.create() }

    DisposableEffect(isConfigured, callbackManager, appId, clientToken) {
        if (!isConfigured) {
            return@DisposableEffect onDispose {}
        }

        val registered = runCatching {
            ensureFacebookSdkInitialized(context, appId, clientToken)
            val loginManager = LoginManager.getInstance()
            loginManager.registerCallback(
                callbackManager,
                object : FacebookCallback<LoginResult> {
                    override fun onSuccess(result: LoginResult) {
                        val token = result.accessToken.token
                        if (token.isBlank()) {
                            currentOnError(context.getString(R.string.auth_facebook_no_token))
                        } else {
                            currentOnToken(token)
                        }
                    }

                    override fun onCancel() {
                        currentOnCancel()
                    }

                    override fun onError(error: FacebookException) {
                        currentOnError(
                            error.localizedMessage ?: context.getString(R.string.auth_facebook_failed)
                        )
                    }
                }
            )
            loginManager
        }.onFailure { err ->
            currentOnError(
                err.localizedMessage ?: context.getString(R.string.auth_facebook_init_failed)
            )
        }.getOrNull()

        onDispose {
            registered?.unregisterCallback(callbackManager)
        }
    }

    return remember(isConfigured, context, registryOwner, callbackManager, appId, clientToken) {
        {
            when {
                !isConfigured -> {
                    currentOnError(
                        context.getString(R.string.auth_facebook_not_configured)
                    )
                }

                registryOwner == null -> {
                    currentOnError(context.getString(R.string.auth_facebook_no_activity))
                }

                else -> {
                    runCatching {
                        ensureFacebookSdkInitialized(context, appId, clientToken)
                        currentOnStart()
                        LoginManager.getInstance().logInWithReadPermissions(
                            registryOwner,
                            callbackManager,
                            listOf("email", "public_profile")
                        )
                    }.onFailure { err ->
                        currentOnError(
                            err.localizedMessage ?: context.getString(R.string.auth_facebook_launch_failed)
                        )
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun ensureFacebookSdkInitialized(
    context: Context,
    appId: String,
    clientToken: String
) {
    if (!FacebookSdk.isInitialized()) {
        FacebookSdk.setApplicationId(appId)
        FacebookSdk.setClientToken(clientToken)
        FacebookSdk.sdkInitialize(context.applicationContext)
    }
}

private tailrec fun Context.findRegistryOwner(): ActivityResultRegistryOwner? = when (this) {
    is ActivityResultRegistryOwner -> this
    is ContextWrapper -> baseContext.findRegistryOwner()
    else -> null
}
