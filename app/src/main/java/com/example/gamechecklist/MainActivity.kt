package com.example.gamechecklist

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/* ============================== Store ============================== */
class Store(private val ctx: Context) {
    private val initial = Repo.load(ctx)
    var games by mutableStateOf(initial.games)
    private set
    var tasks by mutableStateOf(initial.tasks)
    private set
    var settings by mutableStateOf(initial.settings)
    private set

    init {
        Notifier.rescheduleAll(ctx)
    }

    private fun commit(g: List<Game> = games, t: List<Task> = tasks, s: Settings = settings) {
        games = g; tasks = t; settings = s
        Repo.save(ctx, AppData(g, t, s))
        Notifier.rescheduleAll(ctx)
    }

    fun toggle(task: Task, nowMs: Long) {
        val h = settings.resetHour
        val done = isDone(task, nowMs, h)
        commit(t = tasks.map {
            if (it.id == task.id) it.copy(lastDone = if (done) null else keyFor(it, nowMs, h)) else it
        })
    }

    fun addTask(gameId: String, title: String, reset: Reset, weekday: Int, monthDay: Int, every: Int) {
        val t = Task(newId(), gameId, title, reset, weekday, monthDay, every, anchor = todayKey(settings.resetHour))
        commit(t = tasks + t)
    }

    fun removeTask(task: Task) = commit(t = tasks.filter { it.id != task.id })

    fun addGame(name: String) = commit(g = games + Game(newId(), name, 0xFF7A808A))

    fun removeGame(game: Game) {
        Notifier.cancel(ctx, game.id)
        commit(g = games.filter { it.id != game.id }, t = tasks.filter { it.gameId != game.id })
    }

    fun updateSettings(s: Settings) = commit(s = s)
}

/* ============================== Activity ============================== */
class MainActivity : ComponentActivity() {
    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifier.createChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val store = Store(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Root(store)
            }
        }
    }
}

/* ============================== UI ============================== */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(store: Store) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val h = store.settings.resetHour
    var addFor by remember { mutableStateOf<Game?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var delTask by remember { mutableStateOf<Task?>(null) }
    var delGame by remember { mutableStateOf<Game?>(null) }
    val left = nextBoundaryMs(now, h) - now

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Việc game hôm nay", fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Reset lúc ${"%02d".format(h)}:00 · còn ${formatLeft(left)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = { TextButton(onClick = { showSettings = true }) { Text("Cài đặt") } },
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(store.games, key = { it.id }) { g ->
                GameCard(
                    game = g,
                    tasks = store.tasks.filter { it.gameId == g.id },
                    now = now,
                    h = h,
                    onToggle = { store.toggle(it, System.currentTimeMillis()); now = System.currentTimeMillis() },
                    onAdd = { addFor = g },
                    onDeleteTask = { delTask = it },
                    onDeleteGame = { delGame = g },
                )
            }
            item {
                Text(
                    "Chạm để tick · giữ để xoá việc · giữ tên game để xoá game",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                )
            }
        }
    }

    addFor?.let { g ->
        AddTaskDialog(
            game = g,
            onDismiss = { addFor = null },
            onSave = { title, reset, wd, md, ev ->
                store.addTask(g.id, title, reset, wd, md, ev)
                addFor = null
            },
        )
    }

    if (showSettings) {
        SettingsDialog(
            settings = store.settings,
            onDismiss = { showSettings = false },
            onSave = { s, newGame ->
                store.updateSettings(s)
                if (newGame.isNotBlank()) store.addGame(newGame.trim())
                showSettings = false
            },
        )
    }

    delTask?.let { t ->
        ConfirmDialog("Xoá việc", "Xoá \"${t.title}\"?", onDismiss = { delTask = null }) {
            store.removeTask(t); delTask = null
        }
    }
    delGame?.let { g ->
        ConfirmDialog("Xoá game", "Xoá \"${g.name}\" và toàn bộ việc bên trong?", onDismiss = { delGame = null }) {
            store.removeGame(g); delGame = null
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(
    game: Game,
    tasks: List<Task>,
    now: Long,
    h: Int,
    onToggle: (Task) -> Unit,
    onAdd: () -> Unit,
    onDeleteTask: (Task) -> Unit,
    onDeleteGame: () -> Unit,
) {
    val accent = Color(game.color)
    val done = tasks.count { isDone(it, now, h) }
    val sorted = tasks.sortedBy { isDone(it, now, h) }
    val allDone = tasks.isNotEmpty() && done == tasks.size

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(
                Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = onDeleteGame),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 4.dp, height = 18.dp).background(accent, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(10.dp))
                Text(
                    game.name,
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "$done/${tasks.size}",
                    fontWeight = FontWeight.Bold,
                    color = if (allDone) Color(0xFF2EA043) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { if (tasks.isEmpty()) 0f else done / tasks.size.toFloat() },
                color = accent,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))

            sorted.forEach { t ->
                val d = isDone(t, now, h)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onToggle(t) }, onLongClick = { onDeleteTask(t) })
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = d,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = accent),
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Text(
                        t.title,
                        modifier = Modifier.weight(1f).alpha(if (d) 0.5f else 1f),
                        textDecoration = if (d) TextDecoration.LineThrough else TextDecoration.None,
                    )
                    Text(
                        scheduleLabel(t),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onAdd) { Text("＋ Thêm việc") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddTaskDialog(
    game: Game,
    onDismiss: () -> Unit,
    onSave: (title: String, reset: Reset, weekday: Int, monthDay: Int, every: Int) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var reset by remember { mutableStateOf(Reset.DAILY) }
    var weekday by remember { mutableIntStateOf(0) }
    var monthDay by remember { mutableStateOf("1") }
    var every by remember { mutableStateOf("14") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm việc · ${game.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên việc") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text("Lặp lại", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Reset.values().forEach { r ->
                        FilterChip(selected = reset == r, onClick = { reset = r }, label = { Text(r.label) })
                    }
                }
                if (reset == Reset.WEEKLY) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WEEKDAYS.forEachIndexed { i, w ->
                            FilterChip(selected = weekday == i, onClick = { weekday = i }, label = { Text(w) })
                        }
                    }
                }
                if (reset == Reset.MONTHLY) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = monthDay,
                        onValueChange = { monthDay = it.filter(Char::isDigit) },
                        label = { Text("Reset vào ngày (1-28)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
                if (reset == Reset.EVERY) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = every,
                        onValueChange = { every = it.filter(Char::isDigit) },
                        label = { Text("Mỗi bao nhiêu ngày (từ hôm nay)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = {
                    onSave(
                        title.trim(),
                        reset,
                        weekday,
                        (monthDay.toIntOrNull() ?: 1).coerceIn(1, 28),
                        (every.toIntOrNull() ?: 1).coerceAtLeast(1),
                    )
                },
            ) { Text("Thêm") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

@Composable
fun SettingsDialog(settings: Settings, onDismiss: () -> Unit, onSave: (Settings, String) -> Unit) {
    var hour by remember { mutableStateOf(settings.resetHour.toString()) }
    var remind by remember { mutableStateOf(settings.remindBefore.toString()) }
    var notify by remember { mutableStateOf(settings.notify) }
    var newGame by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cài đặt") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = hour,
                    onValueChange = { hour = it.filter(Char::isDigit) },
                    label = { Text("Giờ reset (0-23)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remind,
                    onValueChange = { remind = it.filter(Char::isDigit) },
                    label = { Text("Nhắc trước reset (giờ)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bật thông báo", modifier = Modifier.weight(1f))
                    Switch(checked = notify, onCheckedChange = { notify = it })
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newGame,
                    onValueChange = { newGame = it },
                    label = { Text("Thêm game mới") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    Settings(
                        resetHour = (hour.toIntOrNull() ?: 0).coerceIn(0, 23),
                        remindBefore = (remind.toIntOrNull() ?: 3).coerceIn(1, 23),
                        notify = notify,
                    ),
                    newGame,
                )
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

@Composable
fun ConfirmDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Xoá") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}
