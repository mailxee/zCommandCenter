package com.example.xcommandcenter.pi

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Manage Everything Pi: sends Manage Everything's data to the website (and the Pi) and installs the Pi's viewer. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crash = PiApp.crashFile(application)
        if (crash.exists()) {
            // Shown without Compose, in case Compose is what failed.
            val text = crash.readText()
            crash.delete()
            setContentView(
                android.widget.ScrollView(this).apply {
                    fitsSystemWindows = true
                    addView(
                        android.widget.TextView(this@MainActivity).apply {
                            setTextIsSelectable(true)
                            setPadding(32, 32, 32, 32)
                            this.text = "ME Pi closed last time with this error. Please send a screenshot or copy it. " +
                                "Open ME Pi again to carry on.\n\n$text"
                        },
                    )
                },
            )
            return
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Screen((application as PiApp).settings) }
            }
        }
    }
}

private val Good = Color(0xFF2E7D32)
private val Bad = Color(0xFFC62828)

@Composable
private fun Screen(settings: PiSettings) {
    val s by settings.current.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Manage Everything Pi", style = MaterialTheme.typography.headlineSmall)
        Body(
            "Keeps read-only copies of Manage Everything on your website, so you can view your idea maps and outline from any " +
                "browser: everything marked Me after you sign in, and what you marked Public for anyone. Phone-only items never " +
                "leave the phone. Manage Everything itself stays offline; this app does the sending.",
        )

        // Send now first: it sends to every place switched on below, so it isn't tied to the Pi's buttons.
        val sources = remember { Copy.sources(context, null) }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button({ settings.recordResult(s.lastOk, "Sending…"); SendWorker.now(context) }) { Text("Send now") }
            Spacer(Modifier.width(10.dp))
            Body(
                when {
                    s.toSite && s.toPi -> "To the website and the Pi"
                    s.toSite -> "To the website"
                    s.toPi -> "To the Pi"
                    else -> "Switch on the website or the Pi below"
                },
            )
        }
        if (sources.isEmpty()) {
            Status(false, "Manage Everything isn't installed on this phone.")
        } else if (s.lastResult.isNotEmpty()) {
            Status(s.lastOk, s.lastResult + if (s.lastSent > 0) " · last copy ${when0(s.lastSent)}" else "")
        }
        Body("The first time you send, Manage Everything asks whether to allow this app: open it, then Settings › Data sharing, and allow ME Pi. Then send again.")

        Section("Website")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Send to the website", Modifier.weight(1f))
            Switch(s.toSite, { settings.setToSite(it) })
        }
        var site by remember { mutableStateOf(s.siteAddress) }
        OutlinedTextField(
            site, { site = it; settings.setSiteAddress(it) },
            Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Website") }, singleLine = true,
        )
        Command(s.siteKey, label = "Upload key")
        Body("In Cloudflare, this key is the website's UPLOAD_KEY secret. Without it, the website takes no copies.")
        var siteTest by remember { mutableStateOf<String?>(null) }
        Row(Modifier.padding(top = 4.dp)) {
            OutlinedButton({
                siteTest = "Checking…"
                scope.launch {
                    val (ok, text) = withContext(Dispatchers.IO) { SiteUpload.check(s.siteAddress, s.siteKey) }
                    siteTest = if (ok) "✔ $text" else "✖ $text"
                }
            }) { Text("Test") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.siteAddress.trimEnd('/') + "/private/ideas/"))) } }) { Text("Open mine") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.siteAddress.trimEnd('/') + "/ideas/"))) } }) { Text("Open public") }
        }
        siteTest?.let { Status(it.startsWith("✔"), it) }

        Section("Sending")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Send after changes")
                Body("About ${SendWorker.DELAY_SECONDS / 60}–2 minutes after you change something in Manage Everything.")
            }
            Switch(s.enabled, { on ->
                settings.setEnabled(on)
                if (on) SendWorker.now(context)
            })
        }

        Section("Pi")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Also send to the Pi")
                Body("The full copy, as before, to the viewer on the Pi at home.")
            }
            Switch(s.toPi, { settings.setToPi(it) })
        }
        var address by remember { mutableStateOf(s.address) }
        OutlinedTextField(
            address, { address = it; settings.setAddress(it) },
            Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Pi address") }, singleLine = true,
        )
        var code by remember { mutableStateOf(s.code) }
        OutlinedTextField(
            code, { code = it; settings.setCode(it) },
            Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Upload code") }, singleLine = true,
            supportingText = { Text("The Pi only takes copies with this code. Installing from step 4 below sets it on the Pi.") },
        )
        Row(Modifier.padding(top = 8.dp)) {
            OutlinedButton({
                test = "Checking…"
                scope.launch {
                    val (ok, text) = withContext(Dispatchers.IO) { Copy.status(s.address) }
                    test = if (ok) "✔ The Pi is answering: $text" else "✖ $text"
                }
            }) { Text("Test") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.address))) } }) { Text("Open") }
        }
        test?.let { Status(it.startsWith("✔"), it) }

        HorizontalDivider(Modifier.padding(top = 20.dp))
        Setup(context, s.code, s.address)
    }
}

private fun when0(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

@Composable
private fun Section(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))

@Composable
private fun Body(text: String) =
    Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))

@Composable
private fun Status(ok: Boolean, text: String) =
    Text(text, fontSize = 13.sp, color = if (ok) Good else if (text.endsWith("…")) Color.Unspecified else Bad, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Command(cmd: String, label: String = "command") {
    val clip = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(cmd) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Color(0xFF0B1220), RoundedCornerShape(10.dp)).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(cmd, Modifier.weight(1f).padding(vertical = 10.dp), color = Color(0xFFE8EEF6), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        TextButton({ scope.launch { clip.setClipEntry(ClipEntry(ClipData.newPlainText(label, cmd))) }; copied = true }) { Text(if (copied) "Copied" else "Copy") }
    }
}

@Composable
private fun Step(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Box(Modifier.size(26.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Text("$n", color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); content() }
    }
}

/** Step-by-step guide for installing or updating the viewer on the Pi, as zWeather and zCamera do it. */
@Composable
private fun Setup(context: Context, code: String, piAddress: String) {
    val scope = rememberCoroutineScope()
    val piName = runCatching { Uri.parse(piAddress).host }.getOrNull() ?: "xp3big"
    val share by ShareService.current.collectAsStateWithLifecycle()
    var address by remember { mutableStateOf(CodeServer.wifiAddress()) }
    // The notification shows sharing is on, with a Stop button; sharing works without it too.
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    Section("Set up or update the Pi")
    Body(
        "The viewer runs on the Pi at home ($piName) next to zWeather and zCamera. If the Pi already runs those, " +
            "do step 4 only. Do step 4 again after updating this app, to update the Pi; its copies stay.",
    )
    Step(1, "Flash the SD card (new Pi only)") {
        Body(
            "On a computer, use Raspberry Pi Imager: choose Raspberry Pi OS Lite (64-bit). In its settings set the hostname to $piName, " +
                "your username and password and your Wi-Fi, and turn on Raspberry Pi Connect.",
        )
        TextButton({ open("https://www.raspberrypi.com/documentation/computers/getting-started.html#raspberry-pi-imager") }) { Text("Imager guide") }
    }
    Step(2, "Open the Pi's terminal") {
        Body("Start the Pi, then open its remote shell from connect.raspberrypi.com.")
        TextButton({ open("https://connect.raspberrypi.com") }) { Text("Open Raspberry Pi Connect") }
    }
    Step(3, "Connect the Pi to Tailscale (new Pi only)") {
        Body("Open the link it prints and approve the Pi. If its name isn't $piName, change the Pi address above.")
        Command("curl -fsSL https://tailscale.com/install.sh | sh && sudo tailscale up")
    }
    Step(4, "Send the viewer from this phone to the Pi") {
        Body(
            "Connect the phone to the same Wi-Fi as the Pi and switch sharing on, then paste the command " +
                "into the Pi's terminal. It also sets the upload code shown above.",
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text("Share the Pi viewer", Modifier.weight(1f))
            Switch(share.on, { on ->
                if (on) {
                    address = CodeServer.wifiAddress()
                    if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    ShareService.start(context)
                } else {
                    ShareService.stop(context)
                }
            })
        }
        when {
            !share.on -> {}
            address == null -> Body("✖ This phone isn't on Wi-Fi. Connect to the same Wi-Fi as the Pi, then switch sharing off and on.")
            else -> Command("curl -fsSL http://$address:8767/get | sudo sh")
        }
        if (share.on) Body("Sharing keeps working while you use another app, such as Termux or a browser, for the Pi's terminal.")
        share.log?.let { Text(it, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
    }
    Step(5, "Check it's running") {
        Body("At the end the installer prints the web address. Tap the Pi's Test above (Tailscale on), then Send now at the top, then Open.")
    }
}
