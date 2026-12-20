package app.thedoctor.portal.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.thedoctor.portal.R
import app.thedoctor.portal.data.ApiError
import app.thedoctor.portal.data.Portal
import app.thedoctor.portal.model.AuthConfig
import app.thedoctor.portal.model.Demo
import app.thedoctor.portal.ui.theme.Corner
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.launch
import app.thedoctor.portal.model.Role as PortalRole

/**
 * Username (or email) and password. Accounts are made by the portal's admins; a new account's owner
 * chooses a password from their setup link, on the website, before signing in here.
 */
@Composable
fun SignInPage(portal: Portal) {
    val username = rememberTextFieldState()
    val password = remember { TextFieldState() } // never saved with the page's state
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiError?>(null) }
    var config by remember { mutableStateOf<AuthConfig?>(null) }
    val scope = rememberCoroutineScope()
    val autofill = LocalAutofillManager.current
    val openWeb = rememberWebOpener()

    LaunchedEffect(portal) { config = runCatching { portal.authConfig() }.getOrNull() }

    fun signIn() {
        if (busy) return
        if (username.text.isBlank() || password.text.isEmpty()) {
            error = ApiError(400, "missing", "Enter your username and password.")
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                portal.signIn(username.text.toString(), password.text.toString())
                autofill?.commit() // lets the phone offer to save the password
            } catch (e: ApiError) {
                error = e
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(colors.surface).imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().padding(horizontal = 24.dp, vertical = 48.dp)) {
            Image(painterResource(R.drawable.ic_mark), null, Modifier.size(60.dp))
            Text("Sign in", style = type.display, modifier = Modifier.padding(top = 28.dp).semantics { heading() })
            val org = config?.organization
            Text(
                org?.portal_name?.ifEmpty { null } ?: stringResource(R.string.app_name),
                style = type.bodyLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
            val place = org?.department?.ifEmpty { null } ?: org?.institution.orEmpty()
            if (place.isNotEmpty()) Text(place, style = type.bodyLarge, color = colors.onSurfaceVariant)

            Column(Modifier.padding(top = 36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    state = username,
                    label = { Text("Username or email") },
                    labelPosition = TextFieldLabelPosition.Above(),
                    shape = Corner.field,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    isError = error?.field("username") != null,
                    supportingText = error?.field("username")?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username + ContentType.EmailAddress },
                )
                var visible by rememberSaveable { mutableStateOf(false) }
                OutlinedSecureTextField(
                    state = password,
                    label = { Text("Password") },
                    labelPosition = TextFieldLabelPosition.Above(),
                    shape = Corner.field,
                    textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                    trailingIcon = { IconAction(if (visible) Icons.EyeOff else Icons.Eye, if (visible) "Hide password" else "Show password", { visible = !visible }) },
                    isError = error?.field("password") != null,
                    supportingText = error?.field("password")?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    onKeyboardAction = { signIn() },
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                )
                error?.takeIf { it.field("username") == null && it.field("password") == null }?.let {
                    Text(
                        it.message,
                        style = type.body,
                        color = colors.onErrorContainer,
                        modifier = Modifier.fillMaxWidth().background(colors.errorContainer, Corner.field).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                MainButton("Sign in", ::signIn, Modifier.fillMaxWidth(), busy = busy)
                PlainButton("Forgot your password?", { openWeb("/forgot-password") }, Modifier.align(Alignment.CenterHorizontally))
            }

            Text(
                "Your account is made by the portal’s admins. New here? Open the setup link you were sent to choose a password, then sign in.",
                style = type.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp),
            )
            config?.demo?.let { demo ->
                DemoAccounts(demo) { name ->
                    username.setTextAndPlaceCursorAtEnd(name)
                    password.clearText()
                    password.setTextAndPlaceCursorAtEnd(demo.password)
                    error = null
                }
            }
        }
    }
}

/** Only on servers that run in demo mode. */
@Composable
private fun DemoAccounts(demo: Demo, onPick: (String) -> Unit) {
    Column(Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Demo accounts", style = type.title)
        Text("This server runs in demo mode. Tap an account to fill it in.", style = type.bodySmall, color = colors.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (account in demo.accounts) {
                val role = when (account.role) {
                    PortalRole.Member -> "Student"
                    PortalRole.Leader -> "Group leader"
                    PortalRole.Admin -> "Admin"
                }
                Column(
                    Modifier
                        .clip(Corner.field)
                        .background(colors.secondaryContainer)
                        .clickable(role = Role.Button) { onPick(account.username) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(account.full_name, style = type.label, color = colors.onSecondaryContainer)
                    Text(listOfNotNull(role, account.group_name).joinToString(), style = type.bodySmall, color = colors.onSecondaryContainer)
                }
            }
        }
    }
}
