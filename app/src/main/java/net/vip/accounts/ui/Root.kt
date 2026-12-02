package net.vip.accounts.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import net.vip.accounts.AppContainer
import net.vip.accounts.domain.ReportKind
import net.vip.accounts.domain.TxType

private data class Tab(val route: String, val label: String, val glyph: String)
private val tabs = listOf(
    Tab("home", "الرئيسية", "🏠"), Tab("accounts", "العملاء", "👥"), Tab("entries", "العمليات", "🔁"),
    Tab("reports?kind={kind}&account={account}", "التقارير", "📊"), Tab("more", "المزيد", "⚙️"),
)
private val tabRoutes = setOf("home", "accounts", "entries", "reports?kind={kind}&account={account}", "more")

@Composable
fun VipRoot(c: AppContainer) = VipTheme {
    val d = LocalDensity.current
    val scale by c.fontScale
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * scale)) { Body(c) }
}

@Composable
private fun Body(c: AppContainer) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val showBars = route in tabRoutes

    fun add(type: TxType = TxType.SALE_CASH, account: Long? = null) = nav.navigate("add?type=${type.code}&account=${account ?: -1}&edit=-1&correct=-1")
    fun edit(id: Long) = nav.navigate("add?type=receipt&account=-1&edit=$id&correct=-1")
    fun correct(id: Long) = nav.navigate("add?type=receipt&account=-1&edit=-1&correct=$id")
    fun reports(kind: ReportKind, account: Long? = null) = nav.navigate("reports?kind=${kind.name}&account=${account ?: -1}") { popUpTo("home"); launchSingleTop = true }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.White,
        bottomBar = {
            if (showBars) NavigationBar(containerColor = androidx.compose.ui.graphics.Color.White) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = {
                            if (t.route.startsWith("reports")) reports(ReportKind.TOTALS)
                            else nav.navigate(t.route) { popUpTo("home"); launchSingleTop = true }
                        },
                        icon = { Text(t.glyph, style = MaterialTheme.typography.titleLarge) }, label = { Text(t.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Vip.Red, selectedTextColor = Vip.Red, indicatorColor = Vip.RedSoft,
                            unselectedIconColor = Vip.GreyText, unselectedTextColor = Vip.GreyText),
                    )
                }
            }
        },
        floatingActionButton = {
            if (showBars) FloatingActionButton({ add(TxType.SALE_CASH) }, containerColor = Vip.Red, contentColor = androidx.compose.ui.graphics.Color.White) { Text("+", style = MaterialTheme.typography.headlineMedium) }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home",
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(220)) { -it / 10 } }, exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(220)) }, popExitTransition = { fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { -it / 10 } }) {
            composable("home") {
                HomeScreen(c, pad, onAdd = { add(it) }, onOpenAccount = { nav.navigate("account/$it") }, onAccounts = { nav.navigate("accounts") },
                    onReport = { k -> reports(k) }, onCash = { nav.navigate("cash") }, onOldDebt = { nav.navigate("olddebt") })
            }
            composable("accounts") { AccountsScreen(c, pad, onOpen = { nav.navigate("account/$it") }) }
            composable("entries") { EntriesScreen(c, pad, ::edit, ::correct) }
            composable("reports?kind={kind}&account={account}", listOf(
                navArgument("kind") { type = NavType.StringType; defaultValue = "TOTALS" },
                navArgument("account") { type = NavType.LongType; defaultValue = -1L })) { be ->
                val a = be.arguments!!
                ReportsScreen(c, pad, ReportKind.valueOf(a.getString("kind")!!), a.getLong("account").takeIf { it > 0 })
            }
            composable("more") { MoreScreen(pad) { k ->
                when (k) {
                    "cash" -> nav.navigate("cash"); "incexp" -> nav.navigate("incexp")
                    "dist" -> reports(ReportKind.DISTRIBUTORS); "olddebt" -> nav.navigate("olddebt")
                    else -> nav.navigate("settings/$k")
                }
            } }
            composable("olddebt") {
                OldDebtScreen(c, { nav.popBackStack() }, { nav.navigate("account/$it") }, { add(TxType.PAYMENT, it) }, { add(TxType.OWED_TO_HIM, it) })
            }
            composable("cash") { CashScreen(c, { nav.popBackStack() }, ::edit, ::correct) }
            composable("incexp") { IncomeExpenseScreen(c, { nav.popBackStack() }, { add(it) }, ::edit, ::correct) }
            composable("settings/{section}", listOf(navArgument("section") { type = NavType.StringType })) {
                SettingsHost(c, it.arguments!!.getString("section")!!) { nav.popBackStack() }
            }
            composable("account/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                val id = it.arguments!!.getLong("id")
                AccountDetailScreen(c, id, onBack = { nav.popBackStack() }, onAdd = { a -> add(account = a) },
                    onStatement = { a -> reports(ReportKind.STATEMENT, a) }, onEdit = ::edit, onCorrect = ::correct)
            }
            composable(
                "add?type={type}&account={account}&edit={edit}&correct={correct}",
                listOf(
                    navArgument("type") { type = NavType.StringType; defaultValue = "receipt" },
                    navArgument("account") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("edit") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("correct") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { be ->
                val a = be.arguments!!
                AddScreen(
                    c, TxType.fromCode(a.getString("type")!!), a.getLong("account").takeIf { it > 0 },
                    a.getLong("edit").takeIf { it > 0 }, a.getLong("correct").takeIf { it > 0 }, onBack = { nav.popBackStack() },
                )
            }
        }
    }
}
