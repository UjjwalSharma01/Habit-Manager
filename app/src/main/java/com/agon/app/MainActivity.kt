package com.agon.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.agon.app.data.*
import com.agon.app.reminders.AlarmScheduler
import com.agon.app.ui.components.*
import com.agon.app.ui.screens.*
import com.agon.app.ui.theme.AgonAppTheme
import com.agon.app.viewmodel.DaymarkViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    private var notificationHabit by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) notificationHabit = intent.getStringExtra(AlarmScheduler.EXTRA_HABIT)
        setContent {
            val vm: DaymarkViewModel = viewModel()
            val data = vm.data
            val dark = when (data?.appearance) {
                "Light" -> false
                "Dark" -> true
                else -> isSystemInDarkTheme()
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            AgonAppTheme(darkTheme = dark) {
                if (data == null) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(contentAlignment = Alignment.Center) {
                            if (vm.loadError == null) CircularProgressIndicator()
                            else Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Couldn't open your habits", style = MaterialTheme.typography.titleLarge)
                                Text(vm.loadError.orEmpty(), Modifier.padding(vertical = 12.dp))
                                Button(onClick = vm::load) { Text("Try again") }
                            }
                        }
                    }
                } else {
                    Daymark(vm, data, notificationHabit) { notificationHabit = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationHabit = intent.getStringExtra(AlarmScheduler.EXTRA_HABIT)
    }
}

@Composable
private fun Daymark(vm: DaymarkViewModel, data: DeviceData, openedId: String?, onOpened: () -> Unit) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val destination by nav.currentBackStackEntryAsState()
    val route = destination?.destination?.route ?: "today"
    val messages = remember { SnackbarHostState() }
    var selectedDay by rememberSaveable(vm.today) { mutableLongStateOf(vm.today) }
    var homeReset by rememberSaveable { mutableIntStateOf(0) }
    var notifications by remember { mutableStateOf(AlarmScheduler.notificationsAllowed(context)) }
    var exact by remember { mutableStateOf(AlarmScheduler.exactAllowed(context)) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifications = granted && AlarmScheduler.notificationsAllowed(context)
        if (!notifications) vm.say("Reminders saved. Enable notifications in Settings for alerts.")
    }
    val askNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            catch (_: Exception) { vm.say("Reminder saved. Enable notifications in Android settings.") }
        } else if (!AlarmScheduler.notificationsAllowed(context)) {
            vm.say("Reminder saved. Turn on habit notifications in Settings.")
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notifications = AlarmScheduler.notificationsAllowed(context)
        exact = AlarmScheduler.exactAllowed(context)
        vm.onForeground()
    }
    LaunchedEffect(vm) {
        vm.messages.collectLatest { notice ->
            val result = messages.showSnackbar(notice.text, actionLabel = notice.undo?.let { "Undo" },
                duration = if (notice.undo == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
        }
    }
    LaunchedEffect(vm) { while (true) { delay(30_000); vm.refreshDay() } }
    LaunchedEffect(openedId) {
        if (openedId != null) {
            val habit = data.book.active.firstOrNull { it.id == openedId }
            if (habit != null) {
                selectedDay = vm.today
                nav.popBackStack("today", false)
                nav.navigate("habit/${habit.id}/${vm.today}")
            }
            onOpened()
        }
    }
    val back: () -> Unit = { if (nav.previousBackStackEntry != null) nav.popBackStack() }
    fun openHabit(id: String, day: Long) { nav.navigate("habit/$id/$day") { launchSingleTop = true } }
    fun openProgress(id: String, end: Long, days: Int) { nav.navigate("progress/$id/$end/$days") { launchSingleTop = true } }
    fun editReminder(habit: String?, reminder: String?) {
        nav.navigate("reminder/${habit ?: "choose"}/${reminder ?: "new"}") { launchSingleTop = true }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(messages) },
        bottomBar = {
            if (tabs.any { it.route == route }) {
                TabBar(route) { tab ->
                    if (tab == "today") {
                        selectedDay = vm.today
                        homeReset++
                        if (route != "today") nav.popBackStack("today", false)
                    } else if (route != tab) {
                        nav.navigate(tab) {
                            popUpTo("today") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "today",
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 620.dp).fillMaxWidth(),
            enterTransition = { fadeIn(tween(175)) }, exitTransition = { fadeOut(tween(115)) },
        ) {
            composable("today") {
                HomeScreen(vm, data, selectedDay, { selectedDay = it }, homeReset,
                    add = { nav.navigate("editor/new") { launchSingleTop = true } },
                    details = { openHabit(it, selectedDay.coerceAtMost(vm.today)) })
            }
            composable("insights") {
                InsightsScreen(data.book, vm.today, data.monday, openDay = {
                    selectedDay = it
                    homeReset++
                    nav.popBackStack("today", false)
                }) { id, length -> openProgress(id, vm.today, length) }
            }
            composable("progress/{id}/{end}/{days}") { entry ->
                val habit = data.book.active.firstOrNull { it.id == entry.arguments?.getString("id") }
                if (habit == null) {
                    LaunchedEffect(entry, destination) { if (nav.currentBackStackEntry == entry) back() }
                } else HabitProgressScreen(habit, vm.today, data.monday,
                    entry.arguments?.getString("end")?.toLongOrNull() ?: vm.today,
                    entry.arguments?.getString("days") == "30", back) { openHabit(habit.id, it) }
            }
            composable("reminders") {
                RemindersScreen(vm, data.book, notifications,
                    addHabit = { nav.navigate("editor/new") },
                    add = { editReminder(null, null) }, edit = { editReminder(it.habitId, it.id) },
                    askNotifications = askNotifications)
            }
            composable("settings") {
                SettingsScreen(vm, data, notifications, exact,
                    openSync = { nav.navigate("sync") }, archive = { nav.navigate("archive") })
            }
            composable("sync") { SyncScreen(vm, data, back) }
            composable("archive") { ArchiveScreen(vm, data.book, back) }
            composable("habit/{id}/{day}") { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val day = entry.arguments?.getString("day")?.toLongOrNull() ?: vm.today
                val habit = data.book.active.firstOrNull { it.id == id }
                if (habit == null) {
                    LaunchedEffect(entry, destination) { if (nav.currentBackStackEntry == entry) back() }
                } else HabitDetailsScreen(vm, data, habit, day, back,
                    edit = { nav.navigate("editor/$id") },
                    progress = { openProgress(id, it, 7) },
                    reminder = { editReminder(id, it) })
            }
            composable("editor/{id}") { entry ->
                val id = entry.arguments?.getString("id")
                val habit = data.book.active.firstOrNull { it.id == id }
                if (id != "new" && habit == null) {
                    LaunchedEffect(entry, destination) { if (nav.currentBackStackEntry == entry) back() }
                } else HabitEditorScreen(vm, habit, back, askNotifications) {
                    if (habit == null) {
                        selectedDay = vm.today
                        homeReset++
                        nav.popBackStack("today", false)
                    } else back()
                }
            }
            composable("reminder/{habit}/{id}") { entry ->
                val id = entry.arguments?.getString("id")
                val rule = data.book.rules.firstOrNull { it.id == id }
                val habit = entry.arguments?.getString("habit")
                if (id != "new" && rule == null) {
                    LaunchedEffect(entry, destination) { if (nav.currentBackStackEntry == entry) back() }
                } else ReminderEditorScreen(vm, data.book, habit, rule, back, askNotifications)
            }
        }
    }
}
