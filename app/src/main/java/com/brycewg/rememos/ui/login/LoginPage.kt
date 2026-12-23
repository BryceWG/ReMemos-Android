package com.brycewg.rememos.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.LoginFailureKind
import com.brycewg.rememos.data.repository.LoginResult
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.ReMemosTextField
import com.brycewg.rememos.ui.theme.rememosWarningColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LoginPage(
    onLogin: suspend (serverUrl: String, token: String) -> LoginResult,
) {
    val serverState = rememberTextFieldState()
    // Keep the PAT out of saved instance state; rememberTextFieldState() persists plaintext.
    val tokenState = remember { TextFieldState() }
    var tokenVisible by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<LoginResult.Failure?>(null) }
    val scope = rememberCoroutineScope()

    val serverInput = serverState.text.toString()
    val showCleartextWarning = serverInput.trim().startsWith("http://", ignoreCase = true)
    val maskedTransformation = remember(tokenVisible) {
        if (tokenVisible) {
            null
        } else {
            OutputTransformation {
                val currentLength = length
                if (currentLength > 0) {
                    replace(0, currentLength, "•".repeat(currentLength))
                }
            }
        }
    }

    fun submit() {
        if (isConnecting) return
        val server = serverState.text.toString().trim()
        val token = tokenState.text.toString().trim()
        if (server.isEmpty() || token.isEmpty()) {
            failure = LoginResult.Failure(LoginFailureKind.InvalidInput)
            return
        }
        scope.launch {
            isConnecting = true
            failure = null
            val result = try {
                onLogin(server, token)
            } catch (e: CancellationException) {
                isConnecting = false
                throw e
            } catch (_: Exception) {
                LoginResult.Failure(LoginFailureKind.NetworkUnavailable)
            }
            when (result) {
                is LoginResult.Failure -> failure = result
                is LoginResult.Success -> Unit
            }
            isConnecting = false
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MiuixTheme.textStyles.title1,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                text = stringResource(R.string.login_subtitle),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            ReMemosTextField(
                state = serverState,
                placeholder = stringResource(R.string.login_server_label),
                modifier = Modifier.fillMaxWidth(),
                enabled = !isConnecting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            )
            Text(
                text = stringResource(R.string.login_server_hint),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ReMemosTextField(
                state = tokenState,
                placeholder = stringResource(R.string.login_token_label),
                modifier = Modifier.fillMaxWidth(),
                enabled = !isConnecting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                outputTransformation = maskedTransformation,
                trailingIcon = {
                    ReMemosIconButton(
                        symbol = if (tokenVisible) MiuixIcons.Symbol.Hide else MiuixIcons.Symbol.Show,
                        contentDescription = stringResource(
                            if (tokenVisible) R.string.login_hide_token else R.string.login_show_token,
                        ),
                        onClick = { tokenVisible = !tokenVisible },
                        iconSize = 20.dp,
                    )
                },
            )
            if (showCleartextWarning) {
                val warningColor = rememosWarningColor()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Info),
                        contentDescription = null,
                        tint = warningColor,
                    )
                    Text(
                        text = stringResource(R.string.login_cleartext_warning),
                        style = MiuixTheme.textStyles.footnote1,
                        color = warningColor,
                    )
                }
            }
            failure?.let { currentFailure ->
                Text(
                    text = loginErrorMessage(currentFailure),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = ::submit,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isConnecting,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(
                    text = stringResource(
                        if (isConnecting) R.string.login_connecting else R.string.login_connect,
                    ),
                    style = MiuixTheme.textStyles.button,
                )
            }
        }
    }
}

@Composable
private fun loginErrorMessage(failure: LoginResult.Failure): String = when (failure.kind) {
    LoginFailureKind.InvalidInput -> stringResource(R.string.login_error_invalid_input)
    LoginFailureKind.InvalidServerUrl -> stringResource(R.string.login_error_invalid_server)
    LoginFailureKind.Unauthorized -> stringResource(R.string.login_error_unauthorized)
    LoginFailureKind.NetworkUnavailable -> stringResource(R.string.login_error_network)
    LoginFailureKind.Timeout -> stringResource(R.string.login_error_timeout)
    LoginFailureKind.ServerError -> {
        val status = failure.statusCode
        if (status != null) {
            stringResource(R.string.login_error_server, status)
        } else {
            stringResource(R.string.login_error_server_unknown)
        }
    }
    LoginFailureKind.InvalidResponse -> stringResource(R.string.login_error_invalid_response)
    LoginFailureKind.StorageError -> stringResource(R.string.login_error_storage)
    LoginFailureKind.CrossOriginRedirect -> {
        val target = failure.redirectTarget
        if (target.isNullOrBlank()) {
            stringResource(R.string.login_error_cross_origin_redirect_unknown)
        } else {
            stringResource(R.string.login_error_cross_origin_redirect, target)
        }
    }
}
