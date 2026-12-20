package app.thedoctor.portal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.data.Portal
import app.thedoctor.portal.data.Release
import app.thedoctor.portal.data.ThemeChoice
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.data.findUpdate
import app.thedoctor.portal.model.Role
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.widget.WidgetKind
import app.thedoctor.portal.widget.Widgets
import app.thedoctor.portal.ui.theme.type
import java.io.IOException
import kotlinx.coroutines.launch

private class Link(val title: String, val line: String, val path: String)

private val Links = listOf(
    Link("Change password", "On the portal website.", "/settings"),
    Link("Help and support", "", "/help"),
    Link("Privacy notice", "", "/privacy"),
)

/** Who is signed in, light or dark, and signing out. */
@Composable
fun AccountPage(portal: Portal, widgets: Widgets, data: UserData, close: () -> Unit) {
    val me by data.me.state.collectAsStateWithLifecycle()
    val look by portal.look.collectAsStateWithLifecycle()
    val openWeb = rememberWebOpener()
    val canOffer = remember(widgets) { widgets.canOffer }
    var asking by remember { mutableStateOf(false) }

    Screen(onRefresh = null, bottom = 24.dp) {
        item("top") { TopLine("Settings", start = { IconAction(Icons.ArrowLeft, "Back", close) }) }
        me.value?.let { user ->
            item("me") {
                Row(Modifier.padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val name = user.full_name.ifEmpty { user.username }
                    Initials(name, 72.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = type.headline)
                        val role = when (user.role) {
                            Role.Member -> "Student"
                            Role.Leader -> "Group leader"
                            Role.Admin -> "Admin"
                        }
                        Text(user.reg_no.ifEmpty { user.username }, style = type.body, color = colors.onSurfaceVariant)
                        Text(listOfNotNull(role, user.group?.name).joinToString(), style = type.body, color = colors.onSurfaceVariant)
                    }
                }
            }
        }

        me.value?.let { user ->
            item("notifications") { SectionLabel("Notifications") }
            item("push") { PushChoices(portal.push, data, user) }
        }

        item("appearance") { SectionLabel("Appearance") }
        item("theme") { Choices(listOf(ThemeChoice.Phone to "Phone setting", ThemeChoice.Light to "Light", ThemeChoice.Dark to "Dark"), look.theme, portal::setTheme) }

        if (canOffer) {
            item("widgets") { SectionLabel("Home-screen widgets") }
            itemsIndexed(WidgetKind.entries) { index, kind ->
                GroupRow(index, WidgetKind.entries.size, onClick = { widgets.offer(kind) }) {
                    TitleAndLine(stringResource(kind.title), stringResource(kind.about))
                    Icon(Icons.Plus, "Add to the home screen", Modifier.size(20.dp), tint = colors.primary)
                }
            }
        }

        item("more") { SectionLabel("Account and help") }
        itemsIndexed(Links) { index, link ->
            GroupRow(index, Links.size, onClick = { openWeb(link.path) }) {
                TitleAndLine(link.title, link.line)
                Icon(Icons.ExternalLink, "Opens in the browser", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        }

        item("about") { SectionLabel("This app") }
        item("version") { VersionRow(openWeb) }

        item("out") { TonalButton("Sign out", { asking = true }, Modifier.padding(top = 32.dp).fillMaxWidth()) }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Sign out?") },
            text = { Text("The timetable saved on this phone is removed.") },
            confirmButton = { PlainButton("Sign out", portal::signOut) },
            dismissButton = { PlainButton("Cancel", { asking = false }) },
        )
    }
}

/** Which version this is, and whether there's a newer one. It asks GitHub, so only on a tap. */
@Composable
private fun VersionRow(open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var line by remember { mutableStateOf("Tap to check for a newer one.") }
    var update by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun check() {
        if (busy) return
        busy = true
        line = "Checking…"
        scope.launch {
            line = try {
                update = findUpdate()
                update?.let { "Version ${it.version} is out. Tap to get it." } ?: "This is the newest version."
            } catch (_: IOException) {
                "Couldn’t reach GitHub, where new versions are. Tap to try again."
            }
            busy = false
        }
    }
    GroupRow(0, 1, onClick = { update?.let { open(it.page) } ?: check() }) {
        TitleAndLine("Version ${BuildConfig.VERSION_NAME}", line, wrap = true)
        if (update != null) Icon(Icons.ExternalLink, "Opens in the browser", Modifier.size(18.dp), tint = colors.primary)
    }
}
