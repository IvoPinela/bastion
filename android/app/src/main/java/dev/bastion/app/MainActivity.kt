package dev.bastion.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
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
import dev.bastion.app.ui.files.FilesScreen
import dev.bastion.app.ui.login.LoginScreen
import dev.bastion.app.ui.tenants.TenantsScreen

/** Who is signed in and which house is open. Survives rotation. */
class SessionViewModel : ViewModel() {
    var app by mutableStateOf<AppSession?>(null)
    var house by mutableStateOf<House?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BastionTheme { BastionApp() } }
    }
}

@Composable
private fun BastionApp(session: SessionViewModel = viewModel()) {
    val app = session.app
    if (app == null) {
        LoginScreen(onSignedIn = { session.app = it })
        return
    }
    val repository = app.tenants
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    val signOut = {
        app.signOut()
        session.house = null
        session.app = null
    }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                session = app,
                house = session.house,
                onHouse = { session.house = it },
                onOpen = { nav.navigate(it.route) },
                onSignOut = signOut,
            )
        }
        composable("works") { session.house?.let { WorksScreen(app, it, back) } }
        composable("property") { session.house?.let { PropertyScreen(app, it, back) } }
        composable("finance") { session.house?.let { FinanceScreen(app, it, back) } }
        composable("design") { session.house?.let { DesignScreen(app, it, back) } }
        composable("security") { session.house?.let { SecurityScreen(app, it, back) } }
        composable("tenants") {
            TenantsScreen(
                repository = repository,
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
                repository = repository,
                houseId = session.house?.id.orEmpty(),
                tenantId = id,
                onBack = { nav.popBackStack() },
                onFiles = { nav.navigate("tenant/$id/files") },
            )
        }
        composable("tenant/{id}/files") { entry ->
            FilesScreen(
                repository = repository,
                houseId = session.house?.id.orEmpty(),
                tenantId = entry.arguments?.getString("id").orEmpty(),
                onBack = { nav.popBackStack() },
            )
        }
        composable("calendar") {
            CalendarScreen(
                repository = repository,
                houseId = session.house?.id.orEmpty(),
                onBack = { nav.popBackStack() },
                onOpen = { nav.navigate("tenant/$it") },
            )
        }
    }
}
