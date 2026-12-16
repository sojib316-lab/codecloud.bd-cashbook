package bd.codecloud.cashbook

import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

val Navy = Color(0xFF0B1220); val Navy2 = Color(0xFF31497A); val Gold = Color(0xFFD4AF37)
val Green = Color(0xFF27C46B); val Red = Color(0xFFE5484D); val Glass = Color(0x1AFFFFFF)

fun fmt(v: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale.US); nf.maximumFractionDigits = 2
    return nf.format(v)
}
fun dateStr(ms: Long) = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(ms)
fun timeStr(ms: Long) = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(ms)

sealed class Screen {
    object Splash : Screen(); object Books : Screen()
    data class Detail(val book: Book) : Screen()
    data class Edit(val book: Book, val entry: Entry?, val isIn: Boolean) : Screen()
    data class Reports(val book: Book) : Screen()
    object Settings : Screen()
    object Auth : Screen()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Gold, background = Navy, surface = Color(0xFF101B31), onBackground = Color.White, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Navy) { App() }
            }
        }
    }
}

@Composable
fun Bg(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Navy2, Navy), radius = 1400f)), content = content)
}

@Composable
fun GoldRing(size: Int = 76) {
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(1f, 1.06f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "s")
    Box(Modifier.size(size.dp).scale(pulse).clip(CircleShape)
        .background(Brush.sweepGradient(listOf(Gold, Color(0xFFFFF6D5), Color(0xFF8A6D1F), Gold))).padding(3.dp)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF101B31)), contentAlignment = Alignment.Center) {
            Text("৳", color = Gold, fontSize = (size / 2.4).sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val dao = remember { CashDb.get(ctx).dao() }
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(Screen.Splash) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var exitAsk by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(2400)
        if (screen == Screen.Splash) screen = if (Sync.isLoggedIn(ctx)) Screen.Books else Screen.Auth
        if (Sync.isLoggedIn(ctx)) try { Sync.sync(ctx, dao) } catch (e: Exception) { /* offline: local data only */ }
    }
    // Sync automatically when internet reconnects (offline-first)
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (Sync.isLoggedIn(ctx)) scope.launch { try { Sync.sync(ctx, dao) } catch (e: Exception) {} }
            }
        }
        try { cm?.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb) } catch (e: Exception) {}
        onDispose { try { cm?.unregisterNetworkCallback(cb) } catch (e: Exception) {} }
    }
    // Ensure at least one book (sequential, guarded)
    val books by dao.books().collectAsState(initial = emptyList())
    LaunchedEffect(books) {
        if (books.isEmpty() && screen != Screen.Splash && !busy) {
            busy = true; try { dao.insertBook(Book(name = "My Shop")) } finally { busy = false }
        }
    }

    BackHandler {
        when (val s = screen) {
            is Screen.Books -> exitAsk = true
            is Screen.Detail -> screen = Screen.Books
            is Screen.Edit -> screen = Screen.Detail(s.book)
            is Screen.Reports -> screen = Screen.Detail(s.book)
            is Screen.Settings -> screen = Screen.Books
            is Screen.Splash -> {}
            is Screen.Auth -> exitAsk = true
        }
    }
    if (exitAsk) AlertDialog(onDismissRequest = { exitAsk = false },
        title = { Text("বের হবেন?") }, text = { Text("অ্যাপ থেকে বের হতে চান বস?") },
        confirmButton = { TextButton(onClick = { (ctx as? ComponentActivity)?.finish() }) { Text("হ্যাঁ, বের হব", color = Gold) } },
        dismissButton = { TextButton(onClick = { exitAsk = false }) { Text("না") } })

    Bg {
        AnimatedContent(screen, transitionSpec = {
            (fadeIn(tween(450)) + scaleIn(tween(450), initialScale = 0.97f)) togetherWith
            (fadeOut(tween(350)) + scaleOut(tween(350), targetScale = 0.97f))
        }, label = "screen") { s ->
            when (s) {
                is Screen.Splash -> Splash()
                is Screen.Books -> BooksScreen(books, busy,
                    onOpen = { if (!busy) screen = Screen.Detail(it) },
                    onAdd = { name -> if (!busy) scope.launch { busy = true; try { dao.insertBook(Book(name = name)) } finally { busy = false } } },
                    onRename = { b, name -> scope.launch { dao.updateBook(b.copy(name = name, updatedAt = System.currentTimeMillis())) } },
                    onDelete = { b -> scope.launch { dao.updateBook(b.copy(deleted = true, updatedAt = System.currentTimeMillis())) } },
                    onSettings = { screen = Screen.Settings })
                is Screen.Detail -> DetailScreen(s.book, dao, busy,
                    onBack = { screen = Screen.Books },
                    onAdd = { isIn -> screen = Screen.Edit(s.book, null, isIn) },
                    onEdit = { e -> screen = Screen.Edit(s.book, e, e.isIn) },
                    onDelete = { e -> scope.launch { dao.updateEntry(e.copy(deleted = true, updatedAt = System.currentTimeMillis())) } },
                    onReports = { screen = Screen.Reports(s.book) })
                is Screen.Edit -> EditScreen(s.book, s.entry, s.isIn, busy,
                    onBack = { screen = Screen.Detail(s.book) },
                    onSave = { e ->
                        if (!busy) scope.launch {
                            busy = true
                            try {
                                val now = System.currentTimeMillis()
                                if (e.id == 0L) dao.insertEntry(e.copy(bookId = s.book.id, bookUuid = s.book.uuid, updatedAt = now))
                                else dao.updateEntry(e.copy(updatedAt = now))
                                toast = "সেভ হয়েছে ✓"; screen = Screen.Detail(s.book)
                            } finally { busy = false }
                        }
                    })
                is Screen.Reports -> ReportsScreen(s.book, dao) { screen = Screen.Detail(s.book) }
                is Screen.Settings -> SettingsScreen(dao, books, busy, setBusy = { busy = it }, toast = { toast = it },
                    onLogout = { scope.launch { Sync.logout(ctx); screen = Screen.Auth } }) { screen = Screen.Books }
                is Screen.Auth -> AuthScreen(busy, setBusy = { busy = it }, toast = { toast = it }) {
                    screen = Screen.Books
                    scope.launch { try { toast = Sync.sync(ctx, dao) } catch (e: Exception) {} }
                }
            }
        }
        toast?.let { msg ->
            LaunchedEffect(msg) { delay(2600); toast = null }
            Box(Modifier.fillMaxSize().padding(bottom = 90.dp), contentAlignment = Alignment.BottomCenter) {
                Text(msg, Modifier.clip(RoundedCornerShape(99.dp)).background(Color(0xFF1B2A4A)).border(1.dp, Gold.copy(alpha = .5f), RoundedCornerShape(99.dp)).padding(horizontal = 18.dp, vertical = 10.dp), color = Color.White, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun Splash() {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { show = true }
    val a by animateFloatAsState(if (show) 1f else 0f, tween(900), label = "a")
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.scale(0.8f + 0.2f * a)) { GoldRing(110) }
        Spacer(Modifier.height(22.dp))
        Text("CodeCloud.BD Cashbook", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = Color.White.copy(alpha = a))
        Text("PREMIUM CASHBOOK", color = Gold.copy(alpha = a), fontSize = 11.sp, letterSpacing = 3.sp)
        Spacer(Modifier.height(28.dp))
        LinearProgressIndicator(Modifier.width(150.dp).clip(RoundedCornerShape(99.dp)), color = Gold, trackColor = Glass)
        Spacer(Modifier.height(40.dp))
        Text("Made With Love By: Sojib Khan", color = Color.White.copy(alpha = .65f * a), fontSize = 12.sp)
    }
}

@Composable
fun Header(title: String, sub: String, onBack: (() -> Unit)? = null, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            if (sub.isNotEmpty()) Text(sub, fontSize = 11.sp, color = Gold, letterSpacing = 2.sp)
        }
        right()
    }
}

@Composable
fun Footer() {
    Text("Made With Love By: Sojib Khan", Modifier.fillMaxWidth().padding(12.dp), color = Color.White.copy(alpha = .55f), fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
fun BooksScreen(books: List<Book>, busy: Boolean, onOpen: (Book) -> Unit, onAdd: (String) -> Unit, onRename: (Book, String) -> Unit, onDelete: (Book) -> Unit, onSettings: () -> Unit) {
    var addAsk by remember { mutableStateOf(false) }; var name by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<Book?>(null) }; var renameFor by remember { mutableStateOf<Book?>(null) }; var deleteFor by remember { mutableStateOf<Book?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header("CodeCloud.BD Cashbook", "PREMIUM CASHBOOK") {
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, null, tint = Gold) }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            GoldRing(52); Spacer(Modifier.width(12.dp))
            Column { Text("আপনার বইসমূহ", fontWeight = FontWeight.Bold, color = Color.White); Text("${books.size} টি বই", fontSize = 12.sp, color = Color.White.copy(alpha = .7f)) }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(books, key = { it.id }) { b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Glass)
                    .border(1.dp, Gold.copy(alpha = .35f), RoundedCornerShape(16.dp))
                    .clickable(enabled = !busy) { onOpen(b) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Book, null, tint = Gold); Spacer(Modifier.width(12.dp))
                    Text(b.name, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    IconButton(onClick = { menuFor = b }) { Icon(Icons.Default.MoreVert, null, tint = Color.White.copy(alpha = .8f)) }
                }
            }
            item {
                Button(onClick = { name = ""; addAsk = true }, Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("নতুন বই যোগ করুন", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
        Footer()
    }
    if (addAsk) AlertDialog(onDismissRequest = { addAsk = false }, title = { Text("নতুন বই") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("বইয়ের নাম") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) { onAdd(name.trim()); addAsk = false } }) { Text("যোগ করুন", color = Gold) } },
        dismissButton = { TextButton(onClick = { addAsk = false }) { Text("বাতিল") } })
    menuFor?.let { b ->
        AlertDialog(onDismissRequest = { menuFor = null }, title = { Text(b.name) }, text = { Text("কী করতে চান?") },
            confirmButton = { TextButton(onClick = { name = b.name; renameFor = b; menuFor = null }) { Text("নাম বদলান", color = Gold) } },
            dismissButton = { TextButton(onClick = { deleteFor = b; menuFor = null }) { Text("ডিলিট", color = Red) } })
    }
    renameFor?.let { b ->
        AlertDialog(onDismissRequest = { renameFor = null }, title = { Text("নাম বদলান") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onRename(b, name.trim()); renameFor = null }) { Text("সেভ", color = Gold) } },
            dismissButton = { TextButton(onClick = { renameFor = null }) { Text("বাতিল") } })
    }
    deleteFor?.let { b ->
        AlertDialog(onDismissRequest = { deleteFor = null }, title = { Text("বই ডিলিট করবেন?") }, text = { Text("“${b.name}” বইটি মুছে যাবে।") },
            confirmButton = { TextButton(onClick = { onDelete(b); deleteFor = null }) { Text("ডিলিট", color = Red) } },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("না") } })
    }
}

@Composable
fun DetailScreen(book: Book, dao: CashDao, busy: Boolean, onBack: () -> Unit, onAdd: (Boolean) -> Unit, onEdit: (Entry) -> Unit, onDelete: (Entry) -> Unit, onReports: () -> Unit) {
    val entries by dao.entries(book.id).collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var deleteFor by remember { mutableStateOf<Entry?>(null) }
    val totalIn = entries.filter { it.isIn }.sumOf { it.amount }
    val totalOut = entries.filter { !it.isIn }.sumOf { it.amount }
    val shown = if (query.isBlank()) entries else entries.filter {
        it.remark.contains(query, true) || it.category.contains(query, true) || it.contact.contains(query, true) || it.amount.toString().contains(query)
    }
    // running balance per entry (oldest→newest)
    val balById = remember(entries) {
        var bal = 0.0; val m = mutableMapOf<Long, Double>()
        entries.sortedWith(compareBy({ it.dateMillis }, { it.id })).forEach { bal += if (it.isIn) it.amount else -it.amount; m[it.id] = bal }
        m
    }
    Column(Modifier.fillMaxSize()) {
        Header(book.name, "NET BALANCE ৳ ${fmt(totalIn - totalOut)}", onBack) {
            IconButton(onClick = onReports) { Icon(Icons.Default.BarChart, null, tint = Gold) }
        }
        // Glass balance card (approved premium demo)
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x0DFFFFFF))))
            .border(1.dp, Gold.copy(alpha = .45f), RoundedCornerShape(18.dp)).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(book.name, fontSize = 12.sp, color = Color.White.copy(alpha = .85f))
                Text("● LIVE BALANCE", fontSize = 11.sp, color = Gold, fontWeight = FontWeight.Bold)
            }
            Text("৳ ${fmt(totalIn - totalOut)}", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            val frac = if (totalIn + totalOut > 0) (totalIn / (totalIn + totalOut)).toFloat() else 0.5f
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)).background(Glass)) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Brush.horizontalGradient(listOf(Green, Gold))))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("▲ In ${fmt(totalIn)}", color = Color(0xFF7EE2A8), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("▼ Out ${fmt(totalOut)}", color = Color(0xFFFF9A9A), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp), placeholder = { Text("খুঁজুন — মন্তব্য, ক্যাটাগরি, টাকা…") },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Gold) }, singleLine = true, shape = RoundedCornerShape(14.dp))
        if (shown.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(if (entries.isEmpty()) "কোনো এন্ট্রি নেই — Cash In দিয়ে শুরু করুন" else "কিছু পাওয়া যায়নি", color = Color.White.copy(alpha = .7f))
        } else LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Glass)
                    .clickable(enabled = !busy) { onEdit(e) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background((if (e.isIn) Green else Red).copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                        Icon(if (e.isIn) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, null, tint = if (e.isIn) Green else Red, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.remark.ifBlank { if (e.isIn) "Cash In" else "Cash Out" }, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("${dateStr(e.dateMillis)} · ${timeStr(e.dateMillis)} · ${e.mode}" + if (e.category.isNotBlank()) " · ${e.category}" else "", fontSize = 11.sp, color = Color.White.copy(alpha = .65f))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text((if (e.isIn) "+" else "−") + fmt(e.amount), color = if (e.isIn) Color(0xFF7EE2A8) else Color(0xFFFF9A9A), fontWeight = FontWeight.ExtraBold)
                        Text("Bal: ${fmt(balById[e.id] ?: 0.0)}", fontSize = 10.sp, color = Color.White.copy(alpha = .55f))
                    }
                    IconButton(onClick = { deleteFor = e }) { Icon(Icons.Default.Delete, null, tint = Color.White.copy(alpha = .5f), modifier = Modifier.size(19.dp)) }
                }
            }
            item { Spacer(Modifier.height(6.dp)) }
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onAdd(true) }, Modifier.weight(1f).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Green), shape = RoundedCornerShape(14.dp)) {
                Text("+ Cash In", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
            Button(onClick = { onAdd(false) }, Modifier.weight(1f).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Red), shape = RoundedCornerShape(14.dp)) {
                Text("− Cash Out", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
        Footer()
    }
    deleteFor?.let { e ->
        AlertDialog(onDismissRequest = { deleteFor = null }, title = { Text("এন্ট্রি ডিলিট করবেন?") },
            text = { Text("${if (e.isIn) "+" else "−"}${fmt(e.amount)} · ${e.remark}") },
            confirmButton = { TextButton(onClick = { onDelete(e); deleteFor = null }) { Text("ডিলিট", color = Red) } },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("না") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(book: Book, entry: Entry?, isInInit: Boolean, busy: Boolean, onBack: () -> Unit, onSave: (Entry) -> Unit) {
    var isIn by remember { mutableStateOf(entry?.isIn ?: isInInit) }
    var amount by remember { mutableStateOf(entry?.let { if (it.amount % 1.0 == 0.0) it.amount.toLong().toString() else it.amount.toString() } ?: "") }
    var remark by remember { mutableStateOf(entry?.remark ?: "") }
    var category by remember { mutableStateOf(entry?.category ?: "") }
    var contact by remember { mutableStateOf(entry?.contact ?: "") }
    var mode by remember { mutableStateOf(entry?.mode ?: "Cash") }
    var dateMs by remember { mutableStateOf(entry?.dateMillis ?: System.currentTimeMillis()) }
    var showDate by remember { mutableStateOf(false) }; var showTime by remember { mutableStateOf(false) }
    val modes = listOf("Cash", "Online", "bKash", "Nagad", "Bank")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(if (entry == null) "নতুন এন্ট্রি" else "এন্ট্রি এডিট", book.name.uppercase(), onBack)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { isIn = true }, Modifier.weight(1f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (isIn) Green else Glass, contentColor = Color.White), shape = RoundedCornerShape(13.dp)) { Text("+ Cash In", fontWeight = FontWeight.ExtraBold) }
            Button(onClick = { isIn = false }, Modifier.weight(1f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (!isIn) Red else Glass, contentColor = Color.White), shape = RoundedCornerShape(13.dp)) { Text("− Cash Out", fontWeight = FontWeight.ExtraBold) }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text("টাকার পরিমাণ *") }, prefix = { Text("৳ ", color = Gold, fontWeight = FontWeight.Bold) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(14.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = if (isIn) Color(0xFF7EE2A8) else Color(0xFFFF9A9A)))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { showDate = true }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(13.dp)) {
                Icon(Icons.Default.CalendarMonth, null, tint = Gold); Spacer(Modifier.width(6.dp)); Text(dateStr(dateMs), color = Color.White)
            }
            OutlinedButton(onClick = { showTime = true }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(13.dp)) {
                Icon(Icons.Default.Schedule, null, tint = Gold); Spacer(Modifier.width(6.dp)); Text(timeStr(dateMs), color = Color.White)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(remark, { remark = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("মন্তব্য (Remark)") }, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("ক্যাটাগরি") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(contact, { contact = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("যোগাযোগ (Customer/Supplier)") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(14.dp))
        Text("পেমেন্ট মোড", Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            modes.forEach { m ->
                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Gold, selectedLabelColor = Navy))
            }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = {
            val amt = amount.toDoubleOrNull() ?: 0.0
            if (amt > 0 && !busy) onSave((entry ?: Entry(bookId = book.id, amount = amt, isIn = isIn, dateMillis = dateMs))
                .copy(amount = amt, isIn = isIn, dateMillis = dateMs, remark = remark.trim(), category = category.trim(), contact = contact.trim(), mode = mode))
        }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp), enabled = !busy && (amount.toDoubleOrNull() ?: 0.0) > 0,
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy), shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Navy) else Text("সেভ করুন", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
        Footer()
    }
    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = dateMs)
        DatePickerDialog(onDismissRequest = { showDate = false }, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { sel ->
                    val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                    cal.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
                    dateMs = cal.timeInMillis
                }; showDate = false
            }) { Text("ঠিক আছে", color = Gold) }
        }) { DatePicker(state) }
    }
    if (showTime) {
        val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
        val state = rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false)
        AlertDialog(onDismissRequest = { showTime = false }, title = { Text("সময়") },
            text = { TimePicker(state) },
            confirmButton = { TextButton(onClick = {
                val c = Calendar.getInstance().apply { timeInMillis = dateMs; set(Calendar.HOUR_OF_DAY, state.hour); set(Calendar.MINUTE, state.minute) }
                dateMs = c.timeInMillis; showTime = false
            }) { Text("ঠিক আছে", color = Gold) } },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("বাতিল") } })
    }
}

@Composable
fun ReportsScreen(book: Book, dao: CashDao, onBack: () -> Unit) {
    val entries by dao.entries(book.id).collectAsState(initial = emptyList())
    var range by remember { mutableStateOf("সব") }
    val now = System.currentTimeMillis()
    val filtered = when (range) {
        "আজ" -> entries.filter { dateStr(it.dateMillis) == dateStr(now) }
        "এই মাস" -> entries.filter { SimpleDateFormat("yyyy-MM", Locale.ENGLISH).format(it.dateMillis) == SimpleDateFormat("yyyy-MM", Locale.ENGLISH).format(now) }
        "এই বছর" -> entries.filter { SimpleDateFormat("yyyy", Locale.ENGLISH).format(it.dateMillis) == SimpleDateFormat("yyyy", Locale.ENGLISH).format(now) }
        else -> entries
    }
    val totalIn = filtered.filter { it.isIn }.sumOf { it.amount }; val totalOut = filtered.filter { !it.isIn }.sumOf { it.amount }
    val byCat = filtered.groupBy { it.category.ifBlank { "ক্যাটাগরি ছাড়া" } }
        .mapValues { (_, v) -> v.filter { it.isIn }.sumOf { it.amount } to v.filter { !it.isIn }.sumOf { it.amount } }
        .entries.sortedByDescending { it.value.first + it.value.second }
    val byMonth = filtered.groupBy { SimpleDateFormat("MMM yyyy", Locale.ENGLISH).format(it.dateMillis) }
        .mapValues { (_, v) -> v.filter { it.isIn }.sumOf { it.amount } to v.filter { !it.isIn }.sumOf { it.amount } }
    Column(Modifier.fillMaxSize()) {
        Header("রিপোর্ট", book.name.uppercase(), onBack)
        Row(Modifier.padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("সব", "আজ", "এই মাস", "এই বছর").forEach { r ->
                FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Gold, selectedLabelColor = Navy))
            }
        }
        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Glass)
            .border(1.dp, Gold.copy(alpha = .45f), RoundedCornerShape(18.dp)).padding(16.dp)) {
            Text("নেট ব্যালেন্স", fontSize = 12.sp, color = Color.White.copy(alpha = .8f))
            Text("৳ ${fmt(totalIn - totalOut)}", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("▲ In ${fmt(totalIn)}", color = Color(0xFF7EE2A8), fontWeight = FontWeight.Bold)
                Text("▼ Out ${fmt(totalOut)}", color = Color(0xFFFF9A9A), fontWeight = FontWeight.Bold)
                Text("${filtered.size} এন্ট্রি", color = Color.White.copy(alpha = .75f))
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("ক্যাটাগরি অনুযায়ী", fontWeight = FontWeight.ExtraBold, color = Gold) }
            items(byCat) { (cat, v) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Glass).padding(13.dp)) {
                    Text(cat, Modifier.weight(1f), color = Color.White)
                    Text("+${fmt(v.first)}", color = Color(0xFF7EE2A8), fontWeight = FontWeight.Bold); Spacer(Modifier.width(12.dp))
                    Text("−${fmt(v.second)}", color = Color(0xFFFF9A9A), fontWeight = FontWeight.Bold)
                }
            }
            item { Spacer(Modifier.height(8.dp)); Text("মাস অনুযায়ী", fontWeight = FontWeight.ExtraBold, color = Gold) }
            items(byMonth.entries.toList()) { (m, v) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Glass).padding(13.dp)) {
                    Text(m, Modifier.weight(1f), color = Color.White)
                    Text("+${fmt(v.first)}", color = Color(0xFF7EE2A8), fontWeight = FontWeight.Bold); Spacer(Modifier.width(12.dp))
                    Text("−${fmt(v.second)}", color = Color(0xFFFF9A9A), fontWeight = FontWeight.Bold)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        Footer()
    }
}

@Composable
fun SettingsScreen(dao: CashDao, books: List<Book>, busy: Boolean, setBusy: (Boolean) -> Unit, toast: (String) -> Unit, onLogout: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf(Sync.base(ctx)) }
    var importBook by remember { mutableStateOf<Book?>(null) }
    var exportBook by remember { mutableStateOf<Book?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val book = importBook
        if (uri != null && book != null && !busy) scope.launch {
            setBusy(true)
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: throw Exception("ফাইল পড়া যায়নি")
                val parsed = CsvIO.parse(text)
                if (parsed.isEmpty()) throw Exception("কোনো এন্ট্রি পাওয়া যায়নি")
                dao.insertEntries(parsed.map { p ->
                    Entry(bookId = book.id, bookUuid = book.uuid, amount = p.amount, isIn = p.isIn, dateMillis = p.dateMillis,
                        remark = p.remark, mode = p.mode, entryBy = p.entryBy)
                })
                toast("রিস্টোর হয়েছে ✓ ${parsed.size} টা এন্ট্রি → ${book.name}")
            } catch (e: Exception) { toast("রিস্টোর ব্যর্থ: ${e.message}") } finally { setBusy(false) }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        val book = exportBook
        if (uri != null && book != null && !busy) scope.launch {
            setBusy(true)
            try {
                val list = dao.allEntries().filter { it.bookId == book.id && !it.deleted }
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(CsvIO.export(list).toByteArray(Charsets.UTF_8)) }
                toast("এক্সপোর্ট হয়েছে ✓ ${list.size} টা এন্ট্রি")
            } catch (e: Exception) { toast("এক্সপোর্ট ব্যর্থ: ${e.message}") } finally { setBusy(false) }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("সেটিংস", "ONLINE SYNC · BACKUP", onBack)
        Text("অ্যাকাউন্ট", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.ExtraBold, color = Gold)
        Text("${Sync.name(ctx)} · ${Sync.email(ctx)}", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Color.White.copy(alpha = .85f))
        Text("অফলাইনে ব্যবহার চলবে, অনলাইন হলেই ডাটা সিঙ্ক হবে", Modifier.padding(horizontal = 16.dp), fontSize = 12.sp, color = Color.White.copy(alpha = .65f))
        Spacer(Modifier.height(14.dp))
        Text("অনলাইন সিঙ্ক (নিজের সার্ভার)", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.ExtraBold, color = Gold)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("সার্ভার ঠিকানা") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                if (!busy) scope.launch { setBusy(true); try { Sync.saveBase(ctx, base); toast(Sync.ping(ctx)) } catch (e: Exception) { toast("সংযোগ ব্যর্থ: ${e.message}") } finally { setBusy(false) } }
            }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(13.dp)) { Text("সংযোগ পরীক্ষা", color = Color.White) }
            Button(onClick = {
                if (!busy) scope.launch { setBusy(true); try { Sync.saveBase(ctx, base); toast(Sync.sync(ctx, dao)) } catch (e: Exception) { toast("সিঙ্ক ব্যর্থ: ${e.message}") } finally { setBusy(false) } }
            }, Modifier.weight(1f).height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy), shape = RoundedCornerShape(13.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Navy) else Text("এখন সিঙ্ক করুন", fontWeight = FontWeight.ExtraBold)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("CSV ব্যাকাপ রিস্টোর / এক্সপোর্ট", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.ExtraBold, color = Gold)
        Text("পুরোনো অ্যাপের CSV ব্যাকাপ যেকোনো বইয়ে রিস্টোর করুন", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 12.sp, color = Color.White.copy(alpha = .7f))
        books.forEach { b ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Glass).padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Book, null, tint = Gold); Spacer(Modifier.width(10.dp))
                Text(b.name, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold)
                TextButton(onClick = { importBook = b; importLauncher.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("রিস্টোর", color = Gold) }
                TextButton(onClick = { exportBook = b; exportLauncher.launch("${b.name.replace(" ", "_")}_CashBook.csv") }) { Text("এক্সপোর্ট", color = Gold) }
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onLogout, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp), shape = RoundedCornerShape(13.dp)) {
            Text("লগআউট", color = Red, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(16.dp))
        Footer()
    }
}

@Composable
fun AuthScreen(busy: Boolean, setBusy: (Boolean) -> Unit, toast: (String) -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("login") } // login | register | verify
    var base by remember { mutableStateOf(Sync.base(ctx)) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    fun run(block: suspend () -> String, after: () -> Unit = {}) {
        if (busy) return
        scope.launch { setBusy(true); try { Sync.saveBase(ctx, base); toast(block()); after() }
            catch (e: Exception) { toast(e.message ?: "ব্যর্থ হয়েছে") } finally { setBusy(false) } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(36.dp)); GoldRing(92); Spacer(Modifier.height(16.dp))
        Text("CodeCloud.BD Cashbook", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text(when (mode) { "register" -> "নতুন অ্যাকাউন্ট তৈরি করুন"; "verify" -> "ইমেইল ভেরিফাই করুন"; else -> "লগিন করুন" },
            color = Gold, fontSize = 13.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(22.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Glass)
            .border(1.dp, Gold.copy(alpha = .45f), RoundedCornerShape(18.dp)).padding(18.dp)) {
            if (mode == "register") {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("নাম") }, singleLine = true, shape = RoundedCornerShape(13.dp))
                Spacer(Modifier.height(12.dp))
            }
            OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("ইমেইল") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(12.dp))
            if (mode == "verify") {
                OutlinedTextField(code, { code = it.filter { c -> c.isDigit() }.take(6) }, Modifier.fillMaxWidth(),
                    label = { Text("ইমেইলে পাঠানো ৬ সংখ্যার কোড") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(13.dp))
            } else {
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("পাসওয়ার্ড") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(13.dp))
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), label = { Text("সার্ভার ঠিকানা") }, singleLine = true, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                when (mode) {
                    "register" -> run({ Sync.register(ctx, name.trim(), email, password) }) { mode = "verify" }
                    "verify" -> run({ Sync.verify(ctx, email, code) }) { mode = "login" }
                    else -> run({ Sync.login(ctx, email, password) }) { onDone() }
                }
            }, Modifier.fillMaxWidth().height(54.dp), enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy), shape = RoundedCornerShape(13.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Navy)
                else Text(when (mode) { "register" -> "অ্যাকাউন্ট তৈরি করুন"; "verify" -> "ভেরিফাই করুন"; else -> "লগিন" },
                    fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { mode = if (mode == "login") "register" else "login" }) {
                    Text(if (mode == "login") "নতুন অ্যাকাউন্ট" else "লগিনে ফিরুন", color = Gold)
                }
                if (mode == "verify") TextButton(onClick = { run({ Sync.resend(ctx, email) }) }) { Text("কোড আবার পাঠান", color = Gold) }
                if (mode == "login") TextButton(onClick = { mode = "verify" }) { Text("কোড দিতে হবে?", color = Gold) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("প্রথম সেটআপে ইন্টারনেট লাগবে, পরে অফলাইনেও চলবে", fontSize = 12.sp, color = Color.White.copy(alpha = .65f))
        Footer()
    }
}
