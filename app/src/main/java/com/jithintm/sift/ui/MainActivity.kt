package com.jithintm.sift.ui

import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.jithintm.sift.extras.UpdateCheck
import com.jithintm.sift.extras.Reminders

class AppActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private var asking = false
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.jithintm.sift.data.CrashLog.install(this)
        enableEdgeToEdge()
        applyWindowFlags()
        Reminders.schedule(this)
        // Reopened from Recents, say after an update, Android hands back what first started the app. That was
        // acted on then: doing it again would throw the file picker up out of nowhere.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) open(intent)
        UpdateCheck.schedule(this)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { model.keepSynced() } }
        setContent {
            // A first budget is the moment to ask, so that alerts about it can be shown.
            LaunchedEffect(model.view.budgets.isNotEmpty()) {
                if (model.view.budgets.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && model.prefs.budgetAlerts &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8)
            }
            SiftTheme(model.dark, model.palette) {
                val dark = isDark
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                Surface(Modifier.fillMaxSize()) {
                    val wash = Brush.verticalGradient(0f to washColor, 0.55f to MaterialTheme.colorScheme.background)
                    Box(Modifier.fillMaxSize().background(wash)) {
                    if (model.locked) LockScreen(::unlock) else Root(model, ::applyWindowFlags)
                    }
                }
            }
        }
    }

    /** Asked once, after there is something in the app, so that it is not the first thing seen. */
    private fun askToNotify() {
        if (Build.VERSION.SDK_INT < 33 || !model.updater.enabled || model.prefs.askedNotify || !model.prefs.notifyUpdates || model.view.items.isEmpty()) return
        model.prefs.askedNotify = true
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    /** Keeps the screen out of the recent apps list when asked to. */
    private fun applyWindowFlags() {
        val private = model.prefs.hideRecents || model.prefs.lock
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!private)
        else if (private) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStart() {
        super.onStart()
        model.lookForUpdate()
        askToNotify()
        // A file picker or share sheet leaves the app briefly; only lock after a minute away.
        if (model.prefs.lock && stoppedAt != 0L && android.os.SystemClock.elapsedRealtime() - stoppedAt > 60_000) model.locked = true
        if (model.locked) unlock()
    }

    override fun onResume() {
        super.onResume()
        model.checkBudgets()
        model.reloadMail()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun unlock() {
        if (asking || !model.locked) return
        asking = true
        val builder = BiometricPrompt.Builder(this).setTitle("Unlock")
        if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
        builder.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { asking = false; model.locked = false }
            override fun onAuthenticationError(code: Int, message: CharSequence) { asking = false }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        @Suppress("DEPRECATION")
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        uri?.let { model.read(it) }
        // The + on the home screen widget.
        if (intent.action == com.jithintm.sift.extras.ADD_STATEMENT) model.adding = true
        // A notification or widget opens the screen it is for.
        intent.getStringExtra(com.jithintm.sift.extras.OPEN_SCREEN)?.let { name ->
            if (name == com.jithintm.sift.extras.OpenTo.MAIL) model.adding = true
            model.tab(when (name) {
                com.jithintm.sift.extras.OpenTo.BUDGETS -> Screen.Budgets
                com.jithintm.sift.extras.OpenTo.BILLS -> Screen.Bills
                com.jithintm.sift.extras.OpenTo.INSIGHTS -> Screen.Insights
                com.jithintm.sift.extras.OpenTo.SPENDS -> Screen.Spends
                com.jithintm.sift.extras.OpenTo.CALENDAR -> Screen.Calendar
                com.jithintm.sift.extras.OpenTo.OWES -> Screen.Owes
                com.jithintm.sift.extras.OpenTo.BALANCE -> Screen.Balance
                com.jithintm.sift.extras.OpenTo.GOALS -> Screen.Goals
                com.jithintm.sift.extras.OpenTo.WORTH -> Screen.Worth
                com.jithintm.sift.extras.OpenTo.LEAKS -> Screen.Leaks
                else -> Screen.Home
            })
        }
    }
}

@Composable
private fun LockScreen(unlock: () -> Unit) {
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Icons.Default.Lock, null, Modifier.size(48.dp))
        Text("Sift is locked", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        Button(unlock) { Text("Unlock") }
    }
}

private val tabs = listOf(
    Triple(Screen.Home, "Home", Icons.Default.Home),
    Triple(Screen.Spends, "Spends", Icons.AutoMirrored.Filled.ReceiptLong),
    Triple(Screen.Calendar, "Calendar", Icons.Default.CalendarMonth),
    Triple(Screen.Insights, "Insights", Icons.Default.BarChart),
    Triple(Screen.Owes, "Owes me", Icons.Default.Group),
)

/** The tabs float in an ink pill; the chosen one opens out to show its name. */
@Composable
private fun Tabs(model: AppModel, modifier: Modifier) {
    val current = model.stack.lastOrNull { s -> tabs.any { it.first == s } } ?: Screen.Home
    Surface(modifier.navigationBarsPadding().padding(bottom = 10.dp), CircleShape, Ink, shadowElevation = 8.dp) {
        Row(Modifier.padding(6.dp).animateContentSize(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            tabs.forEach { (target, name, icon) ->
                val on = current == target
                Surface(onClick = { if (target != Screen.Spends) model.search = ""; model.tab(target) }, shape = CircleShape,
                    color = if (on) heroColor else Ink, contentColor = if (on) Ink else Color(0xFFC3CBC8)) {
                    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = if (on) 16.dp else 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Icon(icon, if (on) null else name)
                        if (on) Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun Root(model: AppModel, applyWindowFlags: () -> Unit) {
    val preview = model.importing as? ImportState.Preview
    if (preview != null) { PreviewScreen(model, preview); return }
    (model.importing as? ImportState.Wallet)?.let { WalletPreview(model, it); return }
    (model.importing as? ImportState.Card)?.let { CardPreview(model, it); return }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.read(it) } }
    // With a folder picked, its statements are listed first; without one, straight to the file picker.
    var listing by rememberSaveable { mutableStateOf(false) }
    val browse = { pick.launch(arrayOf("application/pdf")) }
    val add = { if (model.folders.isEmpty() && model.mailFound.isEmpty()) browse() else listing = true }
    LaunchedEffect(model.adding) { if (model.adding) { model.adding = false; add() } }
    if (listing) FilesPanel(model, browse) { listing = false }
    val screen = model.stack.last()
    val snackbar = remember { SnackbarHostState() }
    // Keeps each screen's picked date, filters and scroll position while another is on top.
    val kept = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(model.undo) {
        val change = model.undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(change.first, "Undo", duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) model.doUndo()
    }
    BackHandler(model.stack.size > 1) { model.back() }
    // The pill floats over the screens: no bar, so no edge behind it.
    Box(Modifier.fillMaxSize()) {
            kept.SaveableStateProvider(if (screen is Screen.Detail) "detail/${screen.id}" else screen.toString()) {
                when (screen) {
                    Screen.Home -> HomeScreen(model, add)
                    Screen.Spends -> SpendsScreen(model)
                    Screen.Calendar -> CalendarScreen(model)
                    Screen.Insights -> InsightsScreen(model)
                    Screen.Owes -> OwesScreen(model)
                    is Screen.Detail -> key(screen.id) { DetailScreen(model, screen) }
                    Screen.Review -> ReviewScreen(model)
                    Screen.Bills -> BillsScreen(model)
                    Screen.Budgets -> BudgetsScreen(model)
                    Screen.Recap -> RecapScreen(model)
                    Screen.Trips -> TripsScreen(model)
                    is Screen.Trip -> TripScreen(model, screen.id)
                    Screen.Profiles -> ProfilesScreen(model)
                    Screen.Settings -> SettingsScreen(model, applyWindowFlags)
                    Screen.Goals -> GoalsScreen(model)
                    Screen.Worth -> WorthScreen(model)
                    Screen.Balance -> BalanceScreen(model)
                    Screen.Categories -> CategoriesScreen(model)
                    Screen.Leaks -> LeaksScreen(model)
                    Screen.WhatIf -> WhatIfScreen(model)
                    is Screen.Subject -> SubjectScreen(model, screen.name, screen.place)
                }
            }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp)) { UndoBar(it) }
        if (tabs.any { it.first == screen } && !model.selecting) Tabs(model, Modifier.align(Alignment.BottomCenter))
    }
    ImportDialogs(model)
    UpdatePopup(model)
}
