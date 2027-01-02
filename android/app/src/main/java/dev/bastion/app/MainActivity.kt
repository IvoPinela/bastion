package dev.bastion.app

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.SharedInbox
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.domain.SharedFile
import android.widget.Toast
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import android.content.Intent
import dev.bastion.app.ui.home.QuickExpense
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.bastion.app.data.AppSession
import dev.bastion.app.domain.House
import dev.bastion.app.ui.BastionTheme
import dev.bastion.app.ui.works.WorksScreen
import dev.bastion.app.ui.security.SecurityScreen
import dev.bastion.app.ui.property.PropertyScreen
import dev.bastion.app.ui.home.HomeScreen
import dev.bastion.app.ui.finance.FinanceScreen
import dev.bastion.app.ui.design.DesignScreen
import dev.bastion.app.ui.calendar.CalendarScreen
import dev.bastion.app.ui.detail.TenantDetailScreen
import dev.bastion.app.ui.home.AgendaScreen
import dev.bastion.app.ui.files.FilesScreen
import dev.bastion.app.ui.login.LoginScreen
import dev.bastion.app.ui.tenants.TenantsScreen
import dev.bastion.app.ui.timeline.TimelineScreen
import dev.bastion.app.domain.timeline.TimelineType

/** Who is signed in and which house is open. Survives rotation. */
@HiltViewModel
class SessionViewModel @Inject constructor(
    private val manager: SessionManager,
    private val sharedInbox: SharedInbox,
    private val statements: StatementInbox,
) : ViewModel() {
    var app by mutableStateOf(manager.session)
        private set
    var house by mutableStateOf<House?>(null)
    /** The widget asked for a new expense; waits here until someone is signed in. */
    var quickExpense by mutableStateOf(false)
    /** A file shared by another app, waiting to be told what it is. */
    var shared by mutableStateOf<SharedFile?>(null)
        private set
    /** The shared invoice, on its way to a new expense. */
    var sharedInvoice by mutableStateOf<SharedFile?>(null)
        private set
    /** The notification of a read statement was tapped. */
    var openStatement by mutableStateOf(false)

    fun checkShared() {
        shared = sharedInbox.peek()
    }

    fun useAsInvoice() {
        sharedInvoice = shared
        shared = null
    }

    /** The shared file was used, or is not wanted. */
    fun forgetShared() {
        shared = null
        sharedInvoice = null
        sharedInbox.clear()
    }

    /** False in the demo. */
    fun readStatement(picture: ByteArray): Boolean {
        val owner = app?.client?.owner ?: return false
        statements.submit(owner, picture)
        return true
    }
    var added by mutableStateOf(0)
        private set

    fun expenseAdded() {
        added++
    }

    fun open(session: AppSession) {
        manager.session = session
        app = session
    }

    /** The screen last shown, to tell a change of screen from a rotation. */
    var route: String? = null

    fun close() {
        app?.signOut()
        manager.session = null
        house = null
        quickExpense = false
        openStatement = false
        forgetShared()
        statements.clear()
        app = null
    }
}

/** Asks once signed in, when the owner can tell what the notifications are for. */
@Composable
private fun AskToNotify() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        CheckJob.schedule(context.applicationContext)
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val session: SessionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Not again after a rotation, or when reopened from the recent apps.
        if (savedInstanceState == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        ) read(intent)
        // Also after the process was ended while the choice was open.
        session.checkShared()
        setContent { BastionTheme { BastionApp(session) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    override fun onStop() {
        super.onStop()
        QuickExpenseWidget.refresh(applicationContext)
    }

    private fun read(intent: Intent) {
        when (intent.action) {
            ACTION_ADD_EXPENSE -> session.quickExpense = true
            ACTION_SHARED -> session.checkShared()
            ACTION_OPEN_STATEMENT -> session.openStatement = true
        }
    }
}

@Composable
private fun BastionApp(session: SessionViewModel) {
    val app = session.app
    if (app == null) {
        LoginScreen(onSignedIn = session::open)
        return
    }
    AskToNotify()
    val offline: OfflineViewModel = hiltViewModel()
    SendWhileOpen(offline, app)
    val application = LocalContext.current.applicationContext
    LeaveWhenEnded(app) {
        session.close()
        CheckJob.clear(application)
    }
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    val context = LocalContext.current.applicationContext
    var unsent by remember { mutableStateOf(0) }
    val leave = {
        // Closed first, so that nothing more is saved, then everything kept is removed.
        session.close()
        CheckJob.clear(context)
        offline.forget(app)
    }
    val signOut: () -> Unit = {
        val count = offline.unsent(app)
        if (count > 0) unsent = count else leave()
    }
    if (unsent > 0) {
        DiscardOnSignOut(unsent, signOut = { unsent = 0; leave() }, stay = { unsent = 0 })
    }
    DisposableEffect(nav, app) {
        val moved = NavController.OnDestinationChangedListener { _, destination, _ ->
            // Each screen reads again when entered and marks what is saved data.
            if (session.route != null && session.route != destination.route) {
                app.client?.forgetSavedReads()
            }
            session.route = destination.route
        }
        nav.addOnDestinationChangedListener(moved)
        onDispose { nav.removeOnDestinationChangedListener(moved) }
    }
    fun show(route: String) {
        if (nav.currentDestination?.route != route) nav.navigate(route) { launchSingleTop = true }
    }
    // The tapped notification waits for the house to be known.
    var spending by remember { mutableStateOf(false) }
    LaunchedEffect(session.openStatement, session.house) {
        if (session.openStatement && session.house != null) {
            session.openStatement = false
            spending = true
            show("finance")
        }
    }
    session.shared?.let { file ->
        SharedChooser(
            app, session.house, file,
            onInvoice = { house ->
                session.house = house
                session.useAsInvoice()
                show("works")
            },
            onStatement = { house ->
                val picture = statementPicture(file.data)
                val problem = when {
                    picture == null -> R.string.share_unreadable
                    !session.readStatement(picture) -> R.string.share_demo
                    else -> null
                }
                session.forgetShared()
                if (problem != null) {
                    Toast.makeText(context, problem, Toast.LENGTH_LONG).show()
                } else {
                    session.house = house
                    spending = true
                    show("finance")
                }
            },
            onCancel = session::forgetShared,
        )
    }
    val noticed = hasOfflineNotice(offline, app)
    Column {
        OfflineNotice(offline, app)
        // The notice already covers the status bar.
        val below = if (noticed) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier
        Box(Modifier.weight(1f).then(below)) {
            NavHost(nav, startDestination = "home") {
                composable("home") {
                    HomeScreen(
                        sessionKey = app.hashCode(),
                        house = session.house,
                        onHouse = { session.house = it },
                        onOpen = { nav.navigate(it.route) },
                        onSignOut = signOut,
                        refresh = session.added,
                    )
                }
                composable("timeline") {
                    session.house?.let { house ->
                        TimelineScreen(app.hashCode(), house, back) { entry ->
                            nav.navigate(when (entry.type) {
                                TimelineType.EXPENSE -> "works"
                                TimelineType.PAYMENT, TimelineType.LOAN_CHANGE -> "property"
                                TimelineType.CONDO_WORK -> "finance"
                                TimelineType.PHOTOS_BEFORE, TimelineType.PHOTOS_AFTER ->
                                    "tenant/${entry.tenantId}/files"
                                else -> "tenant/${entry.tenantId}"
                            })
                        }
                    }
                }
                composable("agenda") { session.house?.let { AgendaScreen(app.hashCode(), it, back) } }
                composable("works") {
                    session.house?.let {
                        WorksScreen(app, it, back, session.sharedInvoice, session::forgetShared)
                    }
                }
                composable("property") { session.house?.let { PropertyScreen(it, back) } }
                composable("finance") {
                    session.house?.let {
                        FinanceScreen(it, back, spending) { spending = false }
                    }
                }
                composable("design") { session.house?.let { DesignScreen(app, it, back) } }
                composable("security") { session.house?.let { SecurityScreen(app, it, back) } }
                composable("tenants") {
                    TenantsScreen(
                        house = session.house,
                        onHouse = { session.house = it },
                        onOpen = { nav.navigate("tenant/$it") },
                        onCalendar = { nav.navigate("calendar") },
                        onSignOut = signOut,
                    )
                }
                composable("tenant/{id}") { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    TenantDetailScreen(
                        houseId = session.house?.id.orEmpty(),
                        tenantId = id,
                        onBack = { nav.popBackStack() },
                        onFiles = { nav.navigate("tenant/$id/files") },
                    )
                }
                composable("tenant/{id}/files") { entry ->
                    FilesScreen(
                        houseId = session.house?.id.orEmpty(),
                        tenantId = entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                    )
                }
                composable("calendar") {
                    CalendarScreen(
                        houseId = session.house?.id.orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpen = { nav.navigate("tenant/$it") },
                    )
                }
            }
        }
    }
    if (session.quickExpense) {
        QuickExpense(app.hashCode(), session::expenseAdded) { session.quickExpense = false }
    }
}
