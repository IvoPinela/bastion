package dev.bastion.app

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import dev.bastion.app.data.SessionManager
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

/** Who is signed in and which house is open. Survives rotation. */
@HiltViewModel
class SessionViewModel @Inject constructor(private val manager: SessionManager) : ViewModel() {
    var app by mutableStateOf(manager.session)
        private set
    var house by mutableStateOf<House?>(null)

    fun open(session: AppSession) {
        manager.session = session
        app = session
    }

    fun close() {
        app?.signOut()
        manager.session = null
        house = null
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BastionTheme { BastionApp() } }
    }
}

@Composable
private fun BastionApp(session: SessionViewModel = hiltViewModel()) {
    val app = session.app
    if (app == null) {
        LoginScreen(onSignedIn = session::open)
        return
    }
    AskToNotify()
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    val signOut = session::close
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                sessionKey = app.hashCode(),
                house = session.house,
                onHouse = { session.house = it },
                onOpen = { nav.navigate(it.route) },
                onSignOut = signOut,
            )
        }
        composable("agenda") { session.house?.let { AgendaScreen(app.hashCode(), it, back) } }
        composable("works") { session.house?.let { WorksScreen(app, it, back) } }
        composable("property") { session.house?.let { PropertyScreen(it, back) } }
        composable("finance") { session.house?.let { FinanceScreen(it, back) } }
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
