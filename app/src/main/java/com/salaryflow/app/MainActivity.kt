package com.salaryflow.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.salaryflow.app.ui.datamgr.DataManagementScreen
import com.salaryflow.app.ui.datamgr.DataManagementViewModel
import com.salaryflow.app.ui.detail.DetailScreen
import com.salaryflow.app.ui.detail.DetailViewModel
import com.salaryflow.app.ui.home.HomeScreen
import com.salaryflow.app.ui.home.HomeViewModel
import com.salaryflow.app.ui.schedule.ScheduleScreen
import com.salaryflow.app.ui.schedule.ScheduleViewModel
import com.salaryflow.app.ui.settle.SettlementScreen
import com.salaryflow.app.ui.settle.SettlementViewModel
import com.salaryflow.app.ui.settings.SettingsScreen
import com.salaryflow.app.ui.settings.SettingsViewModel
import com.salaryflow.app.ui.stats.StatsScreen
import com.salaryflow.app.ui.stats.StatsViewModel
import com.salaryflow.app.ui.theme.WebRed
import com.salaryflow.app.ui.theme.SuitRed
import com.salaryflow.app.ui.theme.SalaryFlowTheme
import com.salaryflow.app.ui.theme.TextSecondary

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "首页", Icons.Rounded.Home),
    Tab("schedule", "排班", Icons.Rounded.CalendarMonth),
    Tab("detail", "明细", Icons.Rounded.ReceiptLong),
    Tab("stats", "统计", Icons.Rounded.BarChart),
    Tab("settings", "设置", Icons.Rounded.Settings),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SalaryFlowTheme {
                AppRoot()
            }
        }
    }
}

@Composable
fun AppRoot() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "home"

    Scaffold(
        containerColor = Color(0xFF060E23),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0A1834)) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = { navController.navigate(tab.route) { launchSingleTop = true } },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = WebRed,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary,
                            indicatorColor = SuitRed,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") { val vm: HomeViewModel = viewModel(); HomeScreen(vm, navController::navigate) }
            composable("schedule") { val vm: ScheduleViewModel = viewModel(); ScheduleScreen(vm) }
            composable("detail") { val vm: DetailViewModel = viewModel(); DetailScreen(vm) }
            composable("settings") { val vm: SettingsViewModel = viewModel(); SettingsScreen(vm) }
            composable("stats") { val vm: StatsViewModel = viewModel(); StatsScreen(vm, navController::navigate) }
            composable("settle") { val vm: SettlementViewModel = viewModel(); SettlementScreen(vm) }
            composable("data") { val vm: DataManagementViewModel = viewModel(); DataManagementScreen(vm) }
        }
    }
}
