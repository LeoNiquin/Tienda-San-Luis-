package com.tiendasl.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.os.Bundle
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.runtime.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
fun TiendaApp(ctx: Context) {
    var accessToken by remember { mutableStateOf<String?>(null) }
    if (accessToken == null) {
        SupabaseAccessScreen(onLogin = { token -> accessToken = token })
    } else {
        TiendaPrivateApp(ctx, accessToken!!) { accessToken = null }
    }
}

data class Product(val id: Long, val name: String, val price: Double, val unit: String, val category: String = "Otros")
data class Customer(val id: Long, val name: String, val phoneNumber: String = "")
data class Line(val name: String, val unit: String, val price: Double, val qty: Double, val productId: Long? = null) { val subtotal get() = price * qty }
data class Sale(val date: String, val lines: List<Line>, val total: Double, val customerName: String = "Cliente no especificado", val phoneNumber: String = "", val id: Long = System.currentTimeMillis(), val voidedAt: String = "", val voidReason: String = "", val sourceOrderId: Long? = null)
data class CreditPayment(val date: String, val amount: Double)
data class CreditAccount(val id: Long, val customerName: String, val date: String, val lines: List<Line>, val total: Double, val paid: Double, val balance: Double, val payments: List<CreditPayment> = emptyList(), val phoneNumber: String = "", val cancelledAt: String = "", val creditSales: List<CreditPayment> = emptyList())

private fun writeStoreBackup(context: Context) {
    val prefs=context.getSharedPreferences("tienda_san_luis",Context.MODE_PRIVATE)
    val root=JSONObject().put("backupVersion",2).put("savedAt",System.currentTimeMillis())
        .put("cloudRevision",prefs.getLong("cloud_snapshot_revision",0L))
        .put("cloudSyncPending",prefs.getBoolean("cloud_snapshot_pending",false))
        .put("pendingSalesSync",JSONArray(prefs.getString("pending_sales_sync","[]")))
        .put("products",JSONArray(prefs.getString("products","[]")))
        .put("sales",JSONArray(prefs.getString("sales","[]")))
        .put("credits",JSONArray(prefs.getString("credits","[]")))
        .put("customers",JSONArray(prefs.getString("customers","[]")))
    val dir=context.filesDir
    val target=java.io.File(dir,"tienda_san_luis_backup.json")
    val temp=java.io.File(dir,"tienda_san_luis_backup.tmp")
    val previous=java.io.File(dir,"tienda_san_luis_backup.previous")
    temp.writeText(root.toString(),Charsets.UTF_8)
    if(previous.exists()) previous.delete()
    if(target.exists() && !target.renameTo(previous)) error("No se pudo proteger el respaldo anterior")
    if(!temp.renameTo(target)) {
        if(previous.exists()) previous.renameTo(target)
        error("No se pudo finalizar el respaldo nuevo")
    }
    if(previous.exists()) previous.delete()
    prefs.edit().putLong("backup_last_saved",System.currentTimeMillis()).remove("backup_last_error").commit()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TiendaApp(this) }
    }

    override fun onStop() {
        runCatching { writeStoreBackup(this) }
        super.onStop()
    }
}

private fun cash(v: Double) = "S/ " + String.format(Locale.US, "%.2f", v)
private fun num(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

@Composable
private fun SectionBanner(title: String, subtitle: String, accent: androidx.compose.ui.graphics.Color, symbol: String) {
    val pulse = rememberInfiniteTransition(label="bannerPulse")
    val lift by pulse.animateFloat(
        initialValue=5f, targetValue=9f,
        animationSpec=infiniteRepeatable(tween(1400, easing=FastOutSlowInEasing), repeatMode=RepeatMode.Reverse),
        label="bannerLift"
    )
    var appeared by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if(appeared) 1f else 0.94f, animationSpec=spring(dampingRatio=0.72f, stiffness=260f), label="bannerScale")
    LaunchedEffect(Unit) { appeared=true }
    ElevatedCard(
        modifier=Modifier.fillMaxWidth().graphicsLayer { scaleX=scale; scaleY=scale },
        colors=CardDefaults.elevatedCardColors(containerColor=androidx.compose.ui.graphics.Color(0xFF252B33)),
        elevation=CardDefaults.elevatedCardElevation(defaultElevation=lift.dp),
        shape=MaterialTheme.shapes.large
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Surface(shape=MaterialTheme.shapes.large,color=accent.copy(alpha=0.18f)) {
                Box(Modifier.size(48.dp),contentAlignment=androidx.compose.ui.Alignment.Center) {
                    Text(symbol,color=accent,fontWeight=FontWeight.Black,style=MaterialTheme.typography.titleLarge)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title,color=accent,fontWeight=FontWeight.ExtraBold,style=MaterialTheme.typography.titleMedium)
                Text(subtitle,color=androidx.compose.ui.graphics.Color(0xFFCDD2D8),style=MaterialTheme.typography.bodySmall)
            }
            Surface(Modifier.width(4.dp).height(38.dp),color=accent,shape=MaterialTheme.shapes.small) {}
        }
    }
}

@Composable
private fun Animated3DCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val motion = rememberInfiniteTransition(label = "cardMotion")
    val tilt by motion.animateFloat(
        initialValue = -0.35f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
        label = "cardTilt"
    )
    val elevation by motion.animateFloat(
        initialValue = 7f,
        targetValue = 11f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
        label = "cardElevation"
    )
    ElevatedCard(
        modifier = modifier.graphicsLayer {
            rotationX = tilt
            cameraDistance = 22f * density
        },
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = elevation.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF252B33)),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TiendaPrivateApp(ctx: Context, accessToken: String, onSignOut: () -> Unit) {
    val sound = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 55) }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    fun tapSound() { sound.startTone(ToneGenerator.TONE_PROP_BEEP, 85) }
    fun successSound() { sound.startTone(ToneGenerator.TONE_PROP_ACK, 150) }
    val prefs = remember { ctx.getSharedPreferences("tienda_san_luis", Context.MODE_PRIVATE) }
    var voiceEnabled by remember { mutableStateOf(prefs.getBoolean("voice_enabled", true)) }
    var voiceVolume by remember { mutableFloatStateOf(prefs.getFloat("voice_volume", 0.85f)) }
    var voiceReady by remember { mutableStateOf(false) }
    val speechEngine = remember { TextToSpeech(ctx.applicationContext) { status -> if (status == TextToSpeech.SUCCESS) voiceReady = true } }
    DisposableEffect(speechEngine) { onDispose { speechEngine.stop(); speechEngine.shutdown() } }
    fun announce(text: String) {
        if (voiceEnabled && voiceReady) {
            speechEngine.language = Locale("es", "PE")
            speechEngine.setSpeechRate(0.94f)
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, voiceVolume) }
            speechEngine.speak(text, TextToSpeech.QUEUE_ADD, params, "tienda_san_luis_" + System.currentTimeMillis())
        }
    }
    fun readProducts(): List<Product> = runCatching {
        val a = JSONArray(prefs.getString("products", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Product(it.getLong("id"), it.getString("name"), it.getDouble("price"), it.getString("unit"), it.optString("category", "Otros")) } }
    }.getOrDefault(emptyList())
    fun readSales(): List<Sale> = runCatching {
        val a = JSONArray(prefs.getString("sales", "[]"))
        (0 until a.length()).map { i ->
            val o=a.getJSONObject(i); val ls=o.getJSONArray("lines")
            val lines=(0 until ls.length()).map { j -> ls.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } }
            Sale(o.getString("date"),lines,o.getDouble("total"),o.optString("customerName","Cliente no especificado"),o.optString("phoneNumber",""),o.optLong("id",o.getString("date").hashCode().toLong()),o.optString("voidedAt",""),o.optString("voidReason",""),if(o.has("sourceOrderId") && !o.isNull("sourceOrderId")) o.optLong("sourceOrderId") else null)
        }
    }.getOrDefault(emptyList())
    fun readCustomers(): List<Customer> = runCatching { val a=JSONArray(prefs.getString("customers","[]")); (0 until a.length()).map { i -> a.getJSONObject(i).let { Customer(it.getLong("id"),it.getString("name"),it.optString("phoneNumber","")) } } }.getOrDefault(emptyList())
    // Actualiza una copia local segura; también se ejecuta desde Activity.onStop().
    fun writeAutomaticBackup() {
        runCatching { writeStoreBackup(ctx) }.onFailure {
            prefs.edit().putString("backup_last_error",it.message ?: "Error de respaldo").commit()
        }
    }

    fun readCredits(): List<CreditAccount> = runCatching {
        val a=JSONArray(prefs.getString("credits","[]"))
        (0 until a.length()).map { i ->
            val o=a.getJSONObject(i); val ls=o.getJSONArray("lines"); val ps=o.optJSONArray("payments") ?: JSONArray()
            val lines=(0 until ls.length()).map { j -> ls.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } }
            val payments=(0 until ps.length()).map { j -> ps.getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } }
            CreditAccount(o.getLong("id"),o.getString("customerName"),o.getString("date"),lines,o.getDouble("total"),o.getDouble("paid"),o.getDouble("balance"),payments,o.optString("phoneNumber",""),o.optString("cancelledAt",""),(0 until (o.optJSONArray("creditSales") ?: JSONArray().put(JSONObject().put("date",o.getString("date")).put("amount",o.getDouble("total")))).length()).map { j -> (o.optJSONArray("creditSales") ?: JSONArray().put(JSONObject().put("date",o.getString("date")).put("amount",o.getDouble("total")))).getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } })
        }
    }.getOrDefault(emptyList())
    var credits by remember { mutableStateOf(readCredits()) }
    var customers by remember { mutableStateOf(readCustomers()) }
    var customerFormName by remember { mutableStateOf("") }
        var customerSearch by remember { mutableStateOf("") }
    var paymentAccount by remember { mutableStateOf<CreditAccount?>(null) }
    var saleToVoid by remember { mutableStateOf<Sale?>(null) }
    var saleToDelete by remember { mutableStateOf<Sale?>(null) }
    var creditToDelete by remember { mutableStateOf<CreditAccount?>(null) }
    var voidReason by remember { mutableStateOf("") }
    var cancelAccount by remember { mutableStateOf<CreditAccount?>(null) }
    var paymentAmount by remember { mutableStateOf("") }
    var products by remember { mutableStateOf(readProducts()) }
    var sales by remember { mutableStateOf(readSales()) }
    fun readPendingSaleIds(): Set<Long> = runCatching { val a=JSONArray(prefs.getString("pending_sales_sync","[]")); (0 until a.length()).map { a.getLong(it) }.toSet() }.getOrDefault(emptySet())
    var pendingSaleIds by remember { mutableStateOf(readPendingSaleIds()) }
    var page by remember { mutableIntStateOf(0) }
    var clockTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { delay(30_000); clockTick=System.currentTimeMillis() } }
    var name by remember { mutableStateOf("") }
    var catalogSearch by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("kg") }
    val categories = listOf("Abarrotes","Arroz y menestras","Aceites y condimentos","Enlatados","Bebidas","Lácteos","Panadería","Galletas y bocaditos","Dulces y golosinas","Frutas","Verduras","Limpieza","Higiene personal","Mascotas","Otros")
    var category by remember { mutableStateOf("Abarrotes") }
    var searchText by remember { mutableStateOf("") }
    var filterCategory by remember { mutableStateOf("Todas") }
    var editId by remember { mutableStateOf<Long?>(null) }
    var productToDelete by remember { mutableStateOf<Product?>(null) }
    var chosen by remember { mutableStateOf<Product?>(null) }
    var qty by remember { mutableStateOf("0") }
    var cart by remember { mutableStateOf(listOf<Line>()) }
    var isSavingTransaction by remember { mutableStateOf(false) }
    var showClearCartDialog by remember { mutableStateOf(false) }
    var customerName by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val total=cart.sumOf { it.subtotal }
    val productSyncScope = rememberCoroutineScope()
    val cloudSnapshotScope = rememberCoroutineScope()
    val cloudSnapshotMutex = remember { Mutex() }
    var cloudRevision by remember { mutableLongStateOf(prefs.getLong("cloud_snapshot_revision", 0L)) }
    var cloudSnapshotInitialized by remember { mutableStateOf(false) }
    var cloudSnapshotPending by remember { mutableStateOf(prefs.getBoolean("cloud_snapshot_pending", false)) }
    var cloudSnapshotConflict by remember { mutableStateOf(prefs.getBoolean("cloud_snapshot_conflict", false)) }

    fun buildCloudSnapshot(): JSONObject = JSONObject()
        .put("schemaVersion", 1)
        .put("products", JSONArray(prefs.getString("products", "[]")))
        .put("sales", JSONArray(prefs.getString("sales", "[]")))
        .put("credits", JSONArray(prefs.getString("credits", "[]")))
        .put("customers", JSONArray(prefs.getString("customers", "[]")))

    // El carrito solo puede contener artículos que existan en el catálogo vigente.
    // También se limpia el artículo seleccionado cuando la nube elimina o reemplaza el catálogo.
    fun reconcileCartWithProducts(currentProducts: List<Product>) {
        cart = cart.mapNotNull { line ->
            val current = line.productId?.let { id -> currentProducts.firstOrNull { it.id == id } }
            if (current == null) null
            else line.copy(name = current.name, unit = current.unit, price = current.price)
        }
        chosen = chosen?.let { selected -> currentProducts.firstOrNull { it.id == selected.id } }
    }

    // Revisa también el catálogo inicial y cada actualización: el carrito nunca
    // conserva líneas de productos que ya no existen en la lista vigente.
    LaunchedEffect(products.map { it.id }) {
        reconcileCartWithProducts(products)
    }

    fun applyCloudSnapshot(payload: JSONObject, revision: Long) {
        val editor = prefs.edit()
        listOf("products", "sales", "credits", "customers").forEach { key ->
            if (payload.has(key) && payload.optJSONArray(key) != null) {
                editor.putString(key, payload.getJSONArray(key).toString())
            }
        }
        editor.putLong("cloud_snapshot_revision", revision)
            .putBoolean("cloud_snapshot_pending", false)
            .putString("pending_sales_sync", "[]")
            .commit()
        cloudRevision = revision
        cloudSnapshotPending = false
        cloudSnapshotConflict = false
        prefs.edit().putBoolean("cloud_snapshot_conflict", false).commit()
        products = readProducts()
        reconcileCartWithProducts(products)
        sales = readSales()
        credits = readCredits()
        customers = readCustomers()
        pendingSaleIds = emptySet()
        writeAutomaticBackup()
    }

    fun enqueueCloudSnapshot() {
        cloudSnapshotPending = true
        prefs.edit().putBoolean("cloud_snapshot_pending", true).apply()
        if (!cloudSnapshotInitialized) return
        cloudSnapshotScope.launch {
            cloudSnapshotMutex.withLock {
                try {
                    val next = saveStoreSnapshot(buildCloudSnapshot(), cloudRevision, accessToken)
                    cloudRevision = next
                    cloudSnapshotPending = false
                    prefs.edit().putLong("cloud_snapshot_revision", next)
                        .putBoolean("cloud_snapshot_pending", false).apply()
                    notice = "Información respaldada y sincronizada en la nube."
                } catch (error: Exception) {
                    cloudSnapshotPending = true
                    prefs.edit().putBoolean("cloud_snapshot_pending", true).apply()
                    notice = if (error.message.orEmpty().contains("versión más reciente")) {
                        cloudSnapshotConflict = true
                        prefs.edit().putBoolean("cloud_snapshot_conflict", true).commit()
                        "Hay cambios más recientes en la nube. No se sobrescribieron; revisa la sección Respaldo."
                    } else {
                        "Cambios guardados en este teléfono; pendientes de sincronizar con la nube."
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { writeAutomaticBackup() }

    // Al iniciar: recuperar la nube. Solo se migra el contenido local si todavía
    // no existe un respaldo maestro en Supabase. Si hay cambios offline, se usa
    // la revisión base para impedir que una copia vieja sobrescriba la nube.
    LaunchedEffect(accessToken) {
        try {
            cloudSnapshotMutex.withLock {
                val cloud = fetchStoreSnapshot(accessToken)
                val localHasLocalData = listOf("products", "sales", "credits", "customers").any { key -> runCatching { JSONArray(prefs.getString(key, "[]")).length() > 0 }.getOrDefault(false) }
                val localHasPending = prefs.getBoolean("cloud_snapshot_pending", false) && localHasLocalData
                val localBaseRevision = prefs.getLong("cloud_snapshot_revision", 0L)
                if (cloud == null) {
                    cloudRevision = 0L
                    val next = saveStoreSnapshot(buildCloudSnapshot(), 0L, accessToken)
                    cloudRevision = next
                    prefs.edit().putLong("cloud_snapshot_revision", next)
                        .putBoolean("cloud_snapshot_pending", false).apply()
                    cloudSnapshotPending = false
                } else if (localHasPending || (localHasLocalData && prefs.getLong("cloud_snapshot_revision", 0L) == 0L)) {
                    cloudRevision = localBaseRevision
                    if (cloud.revision == localBaseRevision) {
                        val next = saveStoreSnapshot(buildCloudSnapshot(), localBaseRevision, accessToken)
                        cloudRevision = next
                        prefs.edit().putLong("cloud_snapshot_revision", next)
                            .putBoolean("cloud_snapshot_pending", false).apply()
                        cloudSnapshotPending = false
                    } else {
                        cloudSnapshotPending = true
                        cloudSnapshotConflict = true
                        prefs.edit().putBoolean("cloud_snapshot_conflict", true).commit()
                        notice = "La nube tiene cambios de otra sesión. No se reemplazó ninguna información; revisa la sección Respaldo."
                    }
                } else {
                    applyCloudSnapshot(cloud.payload, cloud.revision)
                    notice = "Información recuperada y actualizada desde la nube."
                }
                cloudSnapshotInitialized = true
            }
        } catch (error: Exception) {
            // Sin conexión se permite trabajar con los datos locales ya guardados.
            cloudSnapshotInitialized = true
            cloudSnapshotPending = true
            prefs.edit().putBoolean("cloud_snapshot_pending", true).apply()
            notice = "Sin conexión con la nube. Los cambios quedarán pendientes: ${error.message.orEmpty()}"
        }

        while (true) {
            if (cloudSnapshotPending && !cloudSnapshotConflict) {
                cloudSnapshotMutex.withLock {
                    try {
                        val cloud = fetchStoreSnapshot(accessToken)
                        val base = prefs.getLong("cloud_snapshot_revision", 0L)
                        if (cloud == null || cloud.revision == base) {
                            val next = saveStoreSnapshot(buildCloudSnapshot(), base, accessToken)
                            cloudRevision = next
                            cloudSnapshotPending = false
                            prefs.edit().putLong("cloud_snapshot_revision", next)
                                .putBoolean("cloud_snapshot_pending", false).apply()
                            notice = "Respaldo en la nube actualizado."
                        } else {
                            // No se envía una copia local sobre una revisión desconocida.
                            cloudRevision = cloud.revision
                            cloudSnapshotConflict = true
                            prefs.edit().putBoolean("cloud_snapshot_conflict", true).commit()
                            notice = "Se detectó una versión más nueva en la nube. Se detuvo la sobrescritura automática para proteger los datos."
                        }
                    } catch (_: Exception) {
                        // Se conserva la cola local y se vuelve a intentar.
                    }
                }
            }
            val batch = sales.filter { it.id in pendingSaleIds }
            for (sale in batch) {
                try {
                    syncSaleToCloud(sale, accessToken)
                    val remaining = pendingSaleIds - sale.id
                    pendingSaleIds = remaining
                    prefs.edit().putString("pending_sales_sync", JSONArray().apply { remaining.forEach { put(it) } }.toString()).apply()
                } catch (_: Exception) {
                    // Permanece en cola y se reintenta automáticamente.
                }
            }
            delay(15000)
        }
    }


    fun storeProducts(v: List<Product>) {
        products=v
        // Mantiene catálogo, selección y carrito siempre sincronizados.
        // Las ventas y fiados históricos no se modifican.
        reconcileCartWithProducts(v)
        prefs.edit().putString("products", JSONArray().apply { v.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("price",it.price).put("unit",it.unit).put("category",it.category)) } }.toString()).apply()
        writeAutomaticBackup()
        enqueueCloudSnapshot()
    }
    fun storeSales(v: List<Sale>) { sales=v; val pending=(pendingSaleIds.filter { id -> v.any { it.id==id } } + v.map { it.id }).toSet(); pendingSaleIds=pending; prefs.edit().putString("pending_sales_sync",JSONArray().apply { pending.forEach { put(it) } }.toString()).putString("sales", JSONArray().apply { v.forEach { s -> put(JSONObject().put("id",s.id).put("date",s.date).put("customerName",s.customerName).put("phoneNumber",s.phoneNumber).put("total",s.total).put("voidedAt",s.voidedAt).put("voidReason",s.voidReason).put("sourceOrderId",s.sourceOrderId).put("lines",JSONArray().apply { s.lines.forEach { put(JSONObject().put("name",it.name).put("unit",it.unit).put("price",it.price).put("qty",it.qty)) } })) } }.toString()).apply(); writeAutomaticBackup(); enqueueCloudSnapshot() }
    fun sendWhatsApp(phone: String, message: String) {
        val digits=phone.filter { it.isDigit() }
        val international=when { digits.length==9 -> "51$digits"; digits.startsWith("51") -> digits; else -> digits }
        if(international.length !in 11..15) { notice="Número de WhatsApp inválido. Usa 9 dígitos de Perú."; return }
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/$international?text=${Uri.encode(message)}"))) }
            .onFailure { notice="No se pudo abrir WhatsApp: ${it.message}" }
    }
    fun receiptText(date: String, customer: String, lines: List<Line>, amount: Double, status: String, paid: Double, balance: Double): String = buildString {
        appendLine("*TIENDA SAN LUIS*")
        appendLine("BOLETA DE VENTA")
        appendLine("Fecha: $date")
        appendLine("Cliente: $customer")
        appendLine("------------------------")
        lines.forEach { appendLine("${it.name}  ${num(it.qty)} ${it.unit} x ${cash(it.price)} = ${cash(it.subtotal)}") }
        appendLine("------------------------")
        appendLine("TOTAL: ${cash(amount)}")
        appendLine("Estado: $status")
        appendLine("Abonado: ${cash(paid)}")
        appendLine("Saldo pendiente: ${cash(balance)}")
        appendLine("¡Gracias por su compra!")
    }
    fun storeCustomers(v: List<Customer>) { customers=v; prefs.edit().putString("customers",JSONArray().apply { v.forEach { c -> put(JSONObject().put("id",c.id).put("name",c.name).put("phoneNumber",c.phoneNumber)) } }.toString()).apply(); writeAutomaticBackup(); enqueueCloudSnapshot() }
    fun storeCredits(v: List<CreditAccount>) {
        credits=v
        prefs.edit().putString("credits",JSONArray().apply { v.forEach { c ->
            put(JSONObject().put("id",c.id).put("customerName",c.customerName).put("phoneNumber",c.phoneNumber).put("date",c.date).put("total",c.total).put("paid",c.paid).put("balance",c.balance)
                .put("lines",JSONArray().apply { c.lines.forEach { put(JSONObject().put("name",it.name).put("unit",it.unit).put("price",it.price).put("qty",it.qty)) } })
                .put("payments",JSONArray().apply { c.payments.forEach { put(JSONObject().put("date",it.date).put("amount",it.amount)) } }).put("cancelledAt",c.cancelledAt).put("creditSales",JSONArray().apply { c.creditSales.forEach { put(JSONObject().put("date",it.date).put("amount",it.amount)) } }))
        } }.toString()).apply()
        writeAutomaticBackup()
        enqueueCloudSnapshot()
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) runCatching {
            val root=JSONObject().put("products",JSONArray(prefs.getString("products","[]"))).put("sales",JSONArray(prefs.getString("sales","[]"))).put("credits",JSONArray(prefs.getString("credits","[]"))).put("customers",JSONArray(prefs.getString("customers","[]")))
            ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(root.toString(2)) }
            notice="Respaldo exportado"
        }.onFailure { notice="Error al exportar: ${it.message}" }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            val root=ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { JSONObject(it.readText()) }
            val pa=root.getJSONArray("products"); val sa=root.optJSONArray("sales") ?: JSONArray(); val customerArray=root.optJSONArray("customers") ?: JSONArray()
            val parsed=(0 until pa.length()).map { pa.getJSONObject(it).let { o -> Product(o.getLong("id"),o.getString("name"),o.getDouble("price"),o.getString("unit"),o.optString("category","Otros")) } }
            storeProducts(parsed)
            val restored=(0 until sa.length()).map { i -> sa.getJSONObject(i).let { o -> val a=o.getJSONArray("lines"); Sale(o.getString("date"),(0 until a.length()).map { j -> a.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } },o.getDouble("total"),o.optString("customerName","Cliente no especificado"),o.optString("phoneNumber",""),o.optLong("id",o.getString("date").hashCode().toLong()),o.optString("voidedAt",""),o.optString("voidReason",""),if(o.has("sourceOrderId") && !o.isNull("sourceOrderId")) o.optLong("sourceOrderId") else null) } }
            storeSales(restored)
            val ca=root.optJSONArray("credits") ?: JSONArray()
            val restoredCredits=(0 until ca.length()).map { i -> ca.getJSONObject(i).let { o ->
                val la=o.getJSONArray("lines"); val pa=o.optJSONArray("payments") ?: JSONArray()
                CreditAccount(o.getLong("id"),o.getString("customerName"),o.getString("date"),
                    (0 until la.length()).map { j -> la.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } },
                    o.getDouble("total"),o.getDouble("paid"),o.getDouble("balance"),
                    (0 until pa.length()).map { j -> pa.getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } },o.optString("phoneNumber",""),o.optString("cancelledAt",""),(0 until (o.optJSONArray("creditSales") ?: JSONArray().put(JSONObject().put("date",o.getString("date")).put("amount",o.getDouble("total")))).length()).map { j -> (o.optJSONArray("creditSales") ?: JSONArray().put(JSONObject().put("date",o.getString("date")).put("amount",o.getDouble("total")))).getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } })
            } }
            storeCredits(restoredCredits)
            val restoredCustomers=(0 until customerArray.length()).map { i -> customerArray.getJSONObject(i).let { o -> Customer(o.getLong("id"),o.getString("name"),o.optString("phoneNumber","")) } }
            storeCustomers(restoredCustomers)
            notice="Importados ${parsed.size} artículos, ${restoredCredits.size} fiados y ${restoredCustomers.size} clientes"
        }.onFailure { notice="Archivo inválido: ${it.message}" }
    }

    val coal = androidx.compose.ui.graphics.Color(0xFF111418)
    val panel = androidx.compose.ui.graphics.Color(0xFF20262D)
    val miningYellow = androidx.compose.ui.graphics.Color(0xFFFFD21F)
    MaterialTheme(colorScheme=darkColorScheme(
        primary=miningYellow, onPrimary=androidx.compose.ui.graphics.Color(0xFF171717),
        secondary=miningYellow, onSecondary=androidx.compose.ui.graphics.Color(0xFF171717),
        background=coal, onBackground=androidx.compose.ui.graphics.Color(0xFFF4F5F6),
        surface=panel, onSurface=androidx.compose.ui.graphics.Color(0xFFF4F5F6),
        surfaceVariant=androidx.compose.ui.graphics.Color(0xFF303840),
        onSurfaceVariant=androidx.compose.ui.graphics.Color(0xFFCBD0D5),
        error=androidx.compose.ui.graphics.Color(0xFFFF6B6B)
    )) {
        Scaffold(
            containerColor=coal,
            topBar={ TopAppBar(
                title={ Column {
                    Text("TIENDA SAN LUIS",fontWeight=FontWeight.Black,color=miningYellow,style=MaterialTheme.typography.titleLarge)
                    Text("CONTROL COMERCIAL",style=MaterialTheme.typography.labelSmall,color=androidx.compose.ui.graphics.Color(0xFFB8BEC5))
                } },
                actions={ TextButton(onClick=onSignOut) { Text("SALIR",color=miningYellow,fontWeight=FontWeight.Bold) } },
                colors=TopAppBarDefaults.topAppBarColors(containerColor=coal)
            ) },
            bottomBar={ NavigationBar(containerColor=panel,contentColor=miningYellow) {
                val navItems = listOf("Artículos" to Icons.Filled.Inventory2, "Precios" to Icons.Filled.PriceChange, "Calculadora" to Icons.Filled.Calculate, "Ventas" to Icons.Filled.ReceiptLong, "Fiados" to Icons.Filled.CreditCard, "Caja" to Icons.Filled.AccountBalanceWallet, "Respaldo" to Icons.Filled.Backup, "Pedidos" to Icons.Filled.ReceiptLong)
                navItems.forEachIndexed { i,item ->
                    val t = item.first
                    NavigationBarItem(selected=page==i,onClick={tapSound();page=i},icon={ Icon(item.second, contentDescription=t) },
                        label={Text(t,style=MaterialTheme.typography.labelSmall)},
                        colors=NavigationBarItemDefaults.colors(
                            selectedIconColor=miningYellow,selectedTextColor=miningYellow,
                            indicatorColor=androidx.compose.ui.graphics.Color(0xFF41472D),
                            unselectedIconColor=androidx.compose.ui.graphics.Color(0xFF9AA1A9),
                            unselectedTextColor=androidx.compose.ui.graphics.Color(0xFF9AA1A9)
                        )
                    )
                }
            } }
        ) { pad ->
            Column(
                Modifier.fillMaxSize()
                    .then(if (page == 0) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .drawBehind {
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    androidx.compose.ui.graphics.Color(0xFF171C22),
                                    androidx.compose.ui.graphics.Color(0xFF101317),
                                    androidx.compose.ui.graphics.Color(0xFF1B2026)
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            )
                        )
                        var x = -size.height
                        while (x < size.width) {
                            drawLine(
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.025f),
                                start = Offset(x, 0f),
                                end = Offset(x + size.height, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                            x += 34.dp.toPx()
                        }
                        var y = 24.dp.toPx()
                        while (y < size.height) {
                            drawLine(
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.012f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1.dp.toPx()
                            )
                            y += 52.dp.toPx()
                        }
                    }
                    .padding(pad)
                    .padding(horizontal=16.dp, vertical=14.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)
            ) {
                if (cloudSnapshotPending) {
                    Text("RESPALDO EN NUBE PENDIENTE · LOS DATOS LOCALES ESTÁN CONSERVADOS", color=androidx.compose.ui.graphics.Color(0xFFFFD21F), fontWeight=FontWeight.Bold)
                } else {
                    Text("NUBE SINCRONIZADA · REVISIÓN $cloudRevision", color=androidx.compose.ui.graphics.Color(0xFF34D399), fontWeight=FontWeight.Bold)
                }
                if (pendingSaleIds.isNotEmpty()) {
                    Text("VENTAS PENDIENTES DE SINCRONIZAR: ${pendingSaleIds.size}", color=androidx.compose.ui.graphics.Color(0xFFFFD21F), fontWeight=FontWeight.Bold)
                }
                when(page) {
                    7 -> {
                        PickupOrdersAdminScreen(accessToken = accessToken, onOrderPaid = { order ->
                            val lines = (0 until order.lines.length()).map { i ->
                                val item = order.lines.getJSONObject(i)
                                Line(item.optString("name"), item.optString("unit"), item.optDouble("price"), item.optDouble("quantity"))
                            }
                            val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                            if(sales.none { it.sourceOrderId==order.id }) storeSales(sales + Sale(date, lines, order.total, order.customerName, order.phone, sourceOrderId=order.id))
                            successSound()
                            notice = "Pedido #${order.id} entregado, pagado y registrado en Ventas."
                        })
                    }
                    0 -> {
                        Card(colors=CardDefaults.cardColors(containerColor=panel), modifier=Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal=14.dp, vertical=8.dp), verticalAlignment=Alignment.CenterVertically) {
                                Text("ARTÍCULOS",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Black,color=miningYellow)
                                Spacer(Modifier.width(10.dp))
                                Text("Registra productos y precios",style=MaterialTheme.typography.labelSmall,color=androidx.compose.ui.graphics.Color(0xFFB8BEC5))
                            }
                        }
                        Text(if(editId==null) "Agregar artículo" else "Editar artículo",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                        val catalogItems = listOf(
                            Triple("Arroz","Abarrotes","kg"), Triple("Azúcar","Abarrotes","kg"), Triple("Fideos","Abarrotes","kg"),
                            Triple("Harina","Abarrotes","kg"), Triple("Avena","Abarrotes","bolsa"), Triple("Quinua","Abarrotes","kg"),
                            Triple("Lentejas","Arroz y menestras","kg"), Triple("Frejol","Arroz y menestras","kg"), Triple("Arveja seca","Arroz y menestras","kg"),
                            Triple("Pallares","Arroz y menestras","kg"), Triple("Garbanzos","Arroz y menestras","kg"), Triple("Maíz cancha","Arroz y menestras","kg"),
                            Triple("Aceite vegetal","Aceites y condimentos","botella"), Triple("Sal","Aceites y condimentos","bolsa"), Triple("Vinagre","Aceites y condimentos","botella"),
                            Triple("Mayonesa","Aceites y condimentos","frasco"), Triple("Kétchup","Aceites y condimentos","frasco"), Triple("Ají molido","Aceites y condimentos","bolsa"),
                            Triple("Atún","Enlatados","lata"), Triple("Sardina","Enlatados","lata"), Triple("Leche evaporada","Enlatados","lata"),
                            Triple("Gaseosa","Bebidas","botella"), Triple("Agua mineral","Bebidas","botella"), Triple("Jugo","Bebidas","caja"),
                            Triple("Refresco en polvo","Bebidas","sobre"), Triple("Bebida energizante","Bebidas","lata"), Triple("Cerveza sin alcohol","Bebidas","botella"),
                            Triple("Leche","Lácteos","litro"), Triple("Yogur","Lácteos","botella"), Triple("Queso","Lácteos","kg"),
                            Triple("Mantequilla","Lácteos","unidad"), Triple("Margarina","Lácteos","unidad"), Triple("Manjar blanco","Lácteos","frasco"),
                            Triple("Pan francés","Panadería","unidad"), Triple("Pan de molde","Panadería","bolsa"), Triple("Bizcocho","Panadería","unidad"),
                            Triple("Galletas","Galletas y bocaditos","paquete"), Triple("Wafer","Galletas y bocaditos","paquete"), Triple("Chizitos","Galletas y bocaditos","bolsa"),
                            Triple("Papas fritas","Galletas y bocaditos","bolsa"), Triple(" cancha serrana","Galletas y bocaditos","bolsa"), Triple("Maní","Galletas y bocaditos","bolsa"),
                            Triple("Caramelos","Dulces y golosinas","unidad"), Triple("Chupetín","Dulces y golosinas","unidad"), Triple("Chocolates","Dulces y golosinas","unidad"),
                            Triple("Chicles","Dulces y golosinas","unidad"), Triple("Gomitas","Dulces y golosinas","bolsa"), Triple("Toffees","Dulces y golosinas","unidad"),
                            Triple("Manzana","Frutas","kg"), Triple("Plátano","Frutas","kg"), Triple("Naranja","Frutas","kg"),
                            Triple("Mandarina","Frutas","kg"), Triple("Papaya","Frutas","kg"), Triple("Limón","Frutas","kg"),
                            Triple("Palta","Frutas","kg"), Triple("Uva","Frutas","kg"), Triple("Piña","Frutas","unidad"),
                            Triple("Papa","Verduras","kg"), Triple("Cebolla","Verduras","kg"), Triple("Tomate","Verduras","kg"),
                            Triple("Zanahoria","Verduras","kg"), Triple("Lechuga","Verduras","unidad"), Triple("Ajo","Verduras","kg"),
                            Triple("Ají","Verduras","kg"), Triple("Pepino","Verduras","kg"), Triple("Yuca","Verduras","kg"),
                            Triple("Detergente","Limpieza","bolsa"), Triple("Lejía","Limpieza","botella"), Triple("Jabón para ropa","Limpieza","unidad"),
                            Triple("Lavavajilla","Limpieza","botella"), Triple("Desinfectante","Limpieza","botella"), Triple("Escoba","Limpieza","unidad"),
                            Triple("Papel higiénico","Higiene personal","paquete"), Triple("Jabón de baño","Higiene personal","unidad"), Triple("Shampoo","Higiene personal","botella"),
                            Triple("Pasta dental","Higiene personal","unidad"), Triple("Desodorante","Higiene personal","unidad"), Triple("Toallas higiénicas","Higiene personal","paquete"),
                            Triple("Comida para perro","Mascotas","bolsa"), Triple("Comida para gato","Mascotas","bolsa")
                        )
                        var catalogExpanded by remember { mutableStateOf(false) }
                        Box(Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick={tapSound();catalogExpanded=true},
                                modifier=Modifier.fillMaxWidth(),
                                contentPadding=PaddingValues(horizontal=12.dp,vertical=14.dp)
                            ) {
                                Text("☷  ELEGIR ARTÍCULO DE LA LISTA",fontWeight=FontWeight.Bold)
                            }
                            DropdownMenu(
                                expanded=catalogExpanded,
                                onDismissRequest={catalogExpanded=false},
                                modifier=Modifier.fillMaxWidth(0.92f).heightIn(max=420.dp)
                            ) {
                                OutlinedTextField(
                                    value=catalogSearch,
                                    onValueChange={catalogSearch=it},
                                    label={Text("Buscar artículo")},
                                    placeholder={Text("Arroz, gaseosa, jabón...")},
                                    singleLine=true,
                                    modifier=Modifier.fillMaxWidth().padding(horizontal=8.dp)
                                )
                                val filteredCatalog = catalogItems.filter {
                                    it.first.contains(catalogSearch.trim(),ignoreCase=true) ||
                                    it.second.contains(catalogSearch.trim(),ignoreCase=true)
                                }
                                Column(Modifier.heightIn(max=330.dp).verticalScroll(rememberScrollState())) {
                                    categories.forEach { cat ->
                                        val itemsInCategory=filteredCatalog.filter { it.second==cat }
                                        if(itemsInCategory.isNotEmpty()) {
                                            Text(cat,modifier=Modifier.padding(start=12.dp,top=8.dp,bottom=4.dp),fontWeight=FontWeight.Bold,color=miningYellow)
                                            itemsInCategory.forEach { item ->
                                                DropdownMenuItem(
                                                    text={Text(item.first)},
                                                    onClick={
                                                        name=item.first
                                                        category=item.second
                                                        unit=item.third
                                                        catalogExpanded=false
                                                        catalogSearch=""
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    if(filteredCatalog.isEmpty()) {
                                        Text("No se encontró. Puedes escribir el nombre manualmente.",modifier=Modifier.padding(12.dp),style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        OutlinedTextField(name,{name=it},label={Text("Nombre del artículo")},modifier=Modifier.fillMaxWidth())
                        OutlinedTextField(price,{price=it},label={Text("Precio en soles")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
                        var expanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded,{expanded=!expanded}) {
                            OutlinedTextField(unit,{},readOnly=true,label={Text("Unidad / presentación")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(expanded,{expanded=false}) { listOf("kg","g","unidad","bolsa","bolsón","saco","botella","paquete","litro","caja","fardo","docena","media docena").forEach { u -> DropdownMenuItem(text={Text(u)},onClick={tapSound();unit=u;expanded=false}) } }
                        }
                        var categoryExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(categoryExpanded,{categoryExpanded=!categoryExpanded}) {
                            OutlinedTextField(category,{},readOnly=true,label={Text("Categoría")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(categoryExpanded,{categoryExpanded=false}) { categories.forEach { c -> DropdownMenuItem(text={Text(c)},onClick={tapSound();category=c;categoryExpanded=false}) } }
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Button(onClick={
                                tapSound()
                                val p=price.replace(",",".").toDoubleOrNull()
                                if(name.isBlank()) notice="Escribe el nombre del artículo antes de guardarlo."
                                else if(p==null || !p.isFinite() || p<=0.0) notice="Ingresa un precio mayor que S/ 0.00 y válido."
                                else if(unit.isBlank()) notice="Selecciona la presentación del artículo."
                                else {
                                    successSound()
                                    val id=editId ?: System.currentTimeMillis()
                                    val savedProduct=Product(id,name.trim(),p,unit,category)
                                    storeProducts(if(editId==null) products+savedProduct else products.map { if(it.id==id) savedProduct else it })
                                    name="";price="";unit="kg";category="Abarrotes";editId=null
                                    notice="Guardando artículo y publicándolo en el catálogo..."
                                    productSyncScope.launch {
                                        runCatching { saveAdminProductToCloud(savedProduct, accessToken) }
                                            .onSuccess { notice="Artículo guardado y visible en el catálogo público." }
                                            .onFailure { notice="Se guardó en este teléfono, pero no se pudo publicar en la nube: ${it.message}. Revisa tu conexión e inténtalo de nuevo." }
                                    }
                                }
                            }) { Text(if(editId==null) "Guardar artículo" else "Actualizar precio") }
                            OutlinedButton(onClick={tapSound();name="";price="";unit="kg";category="Abarrotes";editId=null}) { Text("Limpiar") }
                        }
                        Text("Registrados: ${products.size}",fontWeight=FontWeight.Bold)
                        Text("ARTÍCULOS REGISTRADOS",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,color=miningYellow)
                        val visibleProducts=products
                        visibleProducts.forEach { p ->
                                ListItem(
                                    headlineContent = { Text(p.name) },
                                    supportingContent = { Text("${cash(p.price)} / ${p.unit} · ${p.category}") },
                                    trailingContent = {
                                        Row {
                                            TextButton(onClick = {
                                                tapSound();editId = p.id
                                                name = p.name
                                                price = num(p.price)
                                                unit = p.unit
                                                category = p.category
                                            }) { Text("Editar") }
                                            TextButton(onClick = { tapSound(); productToDelete = p }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                                        }
                                    }
                                )
                                HorizontalDivider()
                        }
                    }
                    1 -> {
                        SectionBanner("LISTA DE PRECIOS", "Consulta rápida de tus productos", androidx.compose.ui.graphics.Color(0xFF38BDF8), "S/")
                        Text("Lista de precios",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        OutlinedTextField(searchText,{searchText=it},label={Text("Buscar artículo")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        var priceFilterExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(priceFilterExpanded,{priceFilterExpanded=!priceFilterExpanded}) {
                            OutlinedTextField(filterCategory,{},readOnly=true,label={Text("Categoría")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(priceFilterExpanded,{priceFilterExpanded=false}) { (listOf("Todas")+categories).forEach { c -> DropdownMenuItem(text={Text(c)},onClick={tapSound();filterCategory=c;priceFilterExpanded=false}) } }
                        }
                        val visiblePrices=products.filter { it.name.contains(searchText,true) && (filterCategory=="Todas" || it.category==filterCategory) }
                        LazyColumn {
                            items(visiblePrices, key = { it.id }) { p ->
                                ListItem(
                                    headlineContent = { Text(p.name) },
                                    supportingContent = { Text("Por ${p.unit} · ${p.category}") },
                                    trailingContent = { Text(cash(p.price), fontWeight = FontWeight.Bold) }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                    2 -> {
                        Column(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                                Text("CALCULADORA",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
                                Text("Venta y fiado",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                                OutlinedTextField(value=customerName,onValueChange={customerName=it},label={Text("Cliente")},placeholder={Text("Nombre y apellido")},modifier=Modifier.weight(1.25f),singleLine=true,textStyle=MaterialTheme.typography.bodySmall)
                                var customerPickerExpanded by remember { mutableStateOf(false) }
                                Box(modifier=Modifier.weight(0.75f)) {
                                    OutlinedButton(onClick={tapSound();customerPickerExpanded=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=3.dp,vertical=4.dp)) { Text("GUARDADOS",maxLines=1,style=MaterialTheme.typography.labelSmall) }
                                    DropdownMenu(expanded=customerPickerExpanded,onDismissRequest={customerPickerExpanded=false}) {
                                        customers.forEach { c -> DropdownMenuItem(text={Text(c.name)},onClick={tapSound();customerName=c.name;phoneNumber=c.phoneNumber;customerPickerExpanded=false}) }
                                        if(customers.isEmpty()) DropdownMenuItem(text={Text("No hay clientes guardados")},onClick={tapSound();customerPickerExpanded=false})
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                                OutlinedTextField(value=phoneNumber,onValueChange={phoneNumber=it.filter { ch -> ch.isDigit() || ch==' ' || ch=='+' }},label={Text("WhatsApp")},placeholder={Text("Número de teléfono")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),modifier=Modifier.weight(1f),singleLine=true,textStyle=MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick={
                                    val clean=customerName.trim()
                                    if(clean.split(Regex("\\s+")).size<2) notice="Escribe nombre y apellido para registrar al cliente"
                                    else if(phoneNumber.filter { it.isDigit() }.length !in 9..15) notice="Ingresa un número de WhatsApp válido"
                                    else {
                                        val existing=customers.firstOrNull { it.name.trim().equals(clean,true) }
                                        val saved=Customer(existing?.id ?: System.currentTimeMillis(),clean,phoneNumber.trim())
                                        storeCustomers(listOf(saved)+customers.filterNot { it.name.trim().equals(clean,true) })
                                        notice="Cliente registrado con su WhatsApp"
                                        successSound()
                                    }
                                },modifier=Modifier.weight(0.85f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=3.dp,vertical=4.dp)) { Text("GUARDAR",style=MaterialTheme.typography.labelSmall,maxLines=1) }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                var productExpanded by remember { mutableStateOf(false) }
                                ExposedDropdownMenuBox(expanded=productExpanded,onExpandedChange={if(it) tapSound();productExpanded=it},modifier=Modifier.weight(1.55f)) {
                                    OutlinedTextField(value=chosen?.let { "${it.name} · ${cash(products.firstOrNull { p -> p.id==it.id }?.price ?: it.price)}" } ?: "Elegir producto",onValueChange={},readOnly=true,label={Text("Artículo")},modifier=Modifier.menuAnchor().fillMaxWidth(),singleLine=true)
                                    ExposedDropdownMenu(expanded=productExpanded,onDismissRequest={productExpanded=false}) {
                                        products.forEach { p -> DropdownMenuItem(text={Text("${p.name} — ${cash(p.price)} / ${p.unit}")},onClick={tapSound();chosen=p;productExpanded=false}) }
                                    }
                                }
                                OutlinedTextField(value=qty,onValueChange={qty=it},label={Text("Cantidad")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(0.65f),singleLine=true)
                            }
                            val quickQuantities=if(chosen?.unit=="kg") listOf("¼" to "0.25","½" to "0.5","¾" to "0.75","1" to "1","1½" to "1.5","2" to "2") else listOf("1" to "1","2" to "2","3" to "3","6" to "6")
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                quickQuantities.forEach { (label,value) ->
                                    OutlinedButton(onClick={tapSound();qty=value},modifier=Modifier.weight(1f).height(38.dp),contentPadding=PaddingValues(horizontal=1.dp,vertical=0.dp)) {
                                        Text(label,style=MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                val previewQty=qty.replace(",",".").toDoubleOrNull()
                                Text(if(chosen!=null && previewQty!=null && previewQty>0) "Importe: ${cash(chosen!!.price*previewQty)}" else "Selecciona artículo y cantidad",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick={successSound();val p=chosen;val q=qty.replace(",",".").toDoubleOrNull();if(p==null||q==null||!q.isFinite()||q<=0) notice="Elige un producto e ingresa una cantidad mayor que cero y válida." else {val latest=products.firstOrNull { it.id==p.id };if(latest==null){chosen=null;notice="Ese artículo ya no está en el catálogo. Actualiza la lista y vuelve a elegir."}else{cart=cart+Line(latest.name,latest.unit,latest.price,q,latest.id);chosen=null;qty="0"}}},enabled=chosen!=null,contentPadding=PaddingValues(horizontal=12.dp,vertical=7.dp)) { Text("AGREGAR") }
                            }
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                            if(cart.isEmpty()) {
                                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                                    Text("La boleta está vacía. Agrega productos para comenzar.",color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                }
                            } else {
                                LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                                    items(cart.size) { index ->
                                        val l=cart[index]
                                        ListItem(
                                            headlineContent={Text(l.name,style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.SemiBold,maxLines=1)},
                                            supportingContent={Text("${num(l.qty)} ${l.unit} × ${cash(l.price)}",style=MaterialTheme.typography.labelSmall)},
                                            trailingContent={
                                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                                                    Text(cash(l.subtotal),fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.bodySmall)
                                                    TextButton(onClick={tapSound();cart=cart.filterIndexed { itemIndex, _ -> itemIndex!=index }},contentPadding=PaddingValues(horizontal=5.dp,vertical=0.dp)) { Text("Quitar",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error) }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                Text("BOLETA · ${cart.size} artículo(s)",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
                                if(cart.isNotEmpty()) TextButton(onClick={tapSound();showClearCartDialog=true},contentPadding=PaddingValues(horizontal=6.dp,vertical=0.dp)) { Text("BORRAR BOLETA",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error) }
                            }
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                            Text("TOTAL: ${cash(total)}",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Button(onClick={if(!isSavingTransaction){isSavingTransaction=true;successSound();if(cart.isEmpty()) notice="Agrega productos" else {val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).apply { timeZone=TimeZone.getTimeZone("America/Lima") }.format(Date());val client=customerName.trim().ifBlank {"Cliente no especificado"};val receipt=receiptText(date,client,cart,total,"PAGADO",total,0.0);storeSales(listOf(Sale(date,cart,total,client,phoneNumber))+sales);announce("Venta registrada correctamente. Total de la venta: S/ " + String.format(Locale.US, "%.2f", total));if(phoneNumber.isNotBlank()) sendWhatsApp(phoneNumber,receipt) else notice="Venta guardada. Agrega un WhatsApp para enviar la boleta.";cart=emptyList();customerName="";phoneNumber=""};productSyncScope.launch { delay(700); isSavingTransaction=false }}},enabled=cart.isNotEmpty() && !isSavingTransaction,modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=6.dp)) { Text(if(isSavingTransaction) "GUARDANDO…" else "PAGAR Y ENVIAR",style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold) }
                                OutlinedButton(onClick={
                                    if(!isSavingTransaction){isSavingTransaction=true;tapSound()
                                    if(cart.isEmpty()) notice="Agrega productos"
                                    else if(customerName.trim().split(Regex("\\s+")).size<2) notice="Escribe nombre y apellido del cliente para registrar el fiado"
                                    else {
                                        val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date())
                                        val existing=credits.firstOrNull { old -> old.balance>0.009 && old.customerName.trim().equals(customerName.trim(),ignoreCase=true) }
                                        val creditLines=cart.map { it.copy(productId=null) }
                                        val account=if(existing!=null) existing.copy(customerName=customerName.trim(),phoneNumber=phoneNumber.ifBlank { existing.phoneNumber },date=date,lines=existing.lines+creditLines,total=existing.total+total,balance=existing.balance+total,creditSales=existing.creditSales+CreditPayment(date,total))
                                            else CreditAccount(System.currentTimeMillis(),customerName.trim(),date,creditLines,total,0.0,total,emptyList(),phoneNumber=phoneNumber,cancelledAt="",creditSales=listOf(CreditPayment(date,total)))
                                        val updatedCredits=if(existing!=null) credits.map { if(it.id==existing.id) account else it } else listOf(account)+credits
                                        storeCredits(updatedCredits)
                                        val savedCustomer=customers.firstOrNull { it.name.trim().equals(customerName.trim(),ignoreCase=true) }
                                        storeCustomers(listOf(Customer(savedCustomer?.id ?: System.currentTimeMillis(),customerName.trim(),phoneNumber.ifBlank { savedCustomer?.phoneNumber ?: "" }))+customers.filterNot { it.name.trim().equals(customerName.trim(),ignoreCase=true) })
                                        val receipt=receiptText(date,customerName.trim(),creditLines,total,"FIADO",0.0,total)
                                        if(phoneNumber.isNotBlank()) sendWhatsApp(phoneNumber,receipt)
                                        cart=emptyList();customerName="";phoneNumber="";notice="Fiado registrado. Saldo pendiente: ${cash(account.balance)}"
                                    }};productSyncScope.launch { delay(700); isSavingTransaction=false }
                                },enabled=cart.isNotEmpty() && !isSavingTransaction,modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=6.dp)) { Text(if(isSavingTransaction) "GUARDANDO…" else "FIAR Y ENVIAR",style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold) }
                            }
                            if(showClearCartDialog) AlertDialog(onDismissRequest={showClearCartDialog=false},title={Text("¿Borrar toda la boleta?")},text={Text("Se borrarán los artículos, el cliente, WhatsApp, el producto seleccionado y la cantidad. No se registrará ningún cobro ni se enviará ninguna boleta. Los clientes guardados no se eliminarán.")},confirmButton={TextButton(onClick={tapSound();cart=emptyList();customerName="";phoneNumber="";chosen=null;qty="0";showClearCartDialog=false;notice="Boleta borrada por completo. Puedes empezar de nuevo."}) { Text("Sí, borrar todo") }},dismissButton={TextButton(onClick={tapSound();showClearCartDialog=false}) { Text("Seguir revisando") }})
                        }
                    }
                    3 -> {
                        SectionBanner("VENTAS", "Historial y control de operaciones", androidx.compose.ui.graphics.Color(0xFFFF6B6B), "↗")
                        Text("Historial de ventas",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Text("Ventas registradas: ${sales.size} · Anuladas: ${sales.count { it.voidedAt.isNotBlank() }}",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFFB8BEC5))
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(sales,key={it.id}) { sale ->
                                Animated3DCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                            Text(sale.date,fontWeight=FontWeight.SemiBold)
                                            Text(if(sale.voidedAt.isNotBlank()) "ANULADA" else "PAGADA",fontWeight=FontWeight.Black,color=if(sale.voidedAt.isNotBlank()) androidx.compose.ui.graphics.Color(0xFFFF6B6B) else androidx.compose.ui.graphics.Color(0xFF34D399))
                                        }
                                        Text("Cliente: ${sale.customerName}",fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
                                        Text(cash(sale.total),fontWeight=FontWeight.Bold)
                                        sale.lines.forEach { Text("${it.name}: ${num(it.qty)} × ${cash(it.price)}") }
                                        if(sale.voidedAt.isNotBlank()) {
                                            Text("Anulada: ${sale.voidedAt}",style=MaterialTheme.typography.bodySmall)
                                            Text("Motivo: ${sale.voidReason}",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFFFFB4AB))
                                        } else {
                                            OutlinedButton(onClick={tapSound();saleToVoid=sale;voidReason=""},modifier=Modifier.fillMaxWidth()) { Text("ANULAR VENTA") }
                                        }
                                        OutlinedButton(onClick={tapSound();saleToDelete=sale},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text("ELIMINAR REGISTRO DE PRUEBA") }
                                    }
                                }
                            }
                            if(sales.isEmpty()) item { Text("Todavía no hay ventas registradas.") }
                        }
                        if(saleToDelete!=null) {
                            val target=saleToDelete!!
                            AlertDialog(
                                onDismissRequest={saleToDelete=null},
                                title={Text("¿Eliminar este registro de venta?")},
                                text={Text("Se quitará definitivamente del historial y del cálculo de Caja. Úsalo solo para eliminar una venta de prueba o un registro ingresado por error. Las ventas reales deben conservarse; esta acción no se puede deshacer.")},
                                confirmButton={TextButton(onClick={
                                    storeSales(sales.filterNot { it.id==target.id })
                                    saleToDelete=null
                                    notice="Registro de venta eliminado del historial y de Caja."
                                    successSound()
                                }) { Text("Sí, eliminar") }},
                                dismissButton={TextButton(onClick={saleToDelete=null}) { Text("Cancelar") }}
                            )
                        }
                        if(saleToVoid!=null) AlertDialog(
                            onDismissRequest={tapSound();saleToVoid=null},
                            title={Text("Confirmar anulación")},
                            text={
                                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    Text("Se conservará el comprobante en el historial, marcado como ANULADO, y dejará de sumar en el cierre quincenal.")
                                    OutlinedTextField(voidReason,{voidReason=it},label={Text("Motivo de anulación")},placeholder={Text("Ej. cantidad ingresada por error")},modifier=Modifier.fillMaxWidth(),minLines=2)
                                }
                            },
                            confirmButton={TextButton(onClick={
                                tapSound()
                                 val target=saleToVoid
                                if(target!=null && voidReason.isNotBlank()) {
                                    val stamp=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale("es","PE")).apply { timeZone=TimeZone.getTimeZone("America/Lima") }.format(Date())
                                    storeSales(sales.map { if(it.id==target.id) it.copy(voidedAt=stamp,voidReason=voidReason.trim()) else it })
                                    notice="Venta anulada y conservada en el historial"
                                    saleToVoid=null;voidReason="";successSound()
                                } else notice="Escribe el motivo de la anulación"
                            }) { Text("Confirmar") }},
                            dismissButton={TextButton(onClick={tapSound();saleToVoid=null;voidReason=""}) { Text("Cancelar") }}
                        )
                    }
                    4 -> {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            item {
                                SectionBanner("FIADOS Y CUENTAS POR COBRAR","Solo aparecen personas con deuda pendiente",androidx.compose.ui.graphics.Color(0xFFFFB74D),"S/")
                                Text("SALDO PENDIENTE: ${cash(credits.filter { it.balance>0.009 }.sumOf { it.balance })}",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
                                Text("Personas que deben: ${credits.filter { it.balance>0.009 }.map { it.customerName.trim().lowercase() }.distinct().size}")
                                Text("FIADOS PENDIENTES",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=androidx.compose.ui.graphics.Color(0xFFFFB74D))
                            }
                            items(credits.filter { it.balance>0.009 },key={it.id}) { c ->
                                Animated3DCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                        Text(c.customerName,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                                        Text("DEBE: ${cash(c.balance)}",fontWeight=FontWeight.Black,color=androidx.compose.ui.graphics.Color(0xFFFFB74D),style=MaterialTheme.typography.titleMedium)
                                        Text("Fecha: ${c.date} · Total: ${cash(c.total)} · Abonado: ${cash(c.paid)}",style=MaterialTheme.typography.bodySmall)
                                        c.lines.forEach { Text("${it.name}: ${num(it.qty)} × ${cash(it.price)}",style=MaterialTheme.typography.bodySmall) }
                                        c.payments.forEachIndexed { index,p -> Text("Abono ${index+1}: ${p.date} — ${cash(p.amount)}",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFF34D399)) }
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                            Button(onClick={tapSound();paymentAccount=c;paymentAmount=""},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp,vertical=8.dp)) { Text("ABONAR") }
                                            OutlinedButton(onClick={tapSound();cancelAccount=c},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp,vertical=8.dp)) { Text("PAGAR TODO") }
                                            OutlinedButton(onClick={tapSound();creditToDelete=c},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp,vertical=8.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text("ELIMINAR") }
                                        }
                                        if(c.phoneNumber.isNotBlank()) TextButton(onClick={tapSound();sendWhatsApp(c.phoneNumber,receiptText(c.date,c.customerName,c.lines,c.total,"FIADO · SALDO PENDIENTE",c.paid,c.balance))},modifier=Modifier.fillMaxWidth()) { Text("Enviar estado de cuenta por WhatsApp") }
                                    }
                                }
                            }
                            if(credits.none { it.balance>0.009 }) item { Text("No hay deudas pendientes.",color=androidx.compose.ui.graphics.Color(0xFF34D399)) }
                            if(credits.none { it.balance>0.009 }) item { Text("No hay personas con deudas pendientes.",color=androidx.compose.ui.graphics.Color(0xFF34D399)) }
                        }
                        if(creditToDelete!=null) {
                            val target=creditToDelete!!
                            AlertDialog(onDismissRequest={creditToDelete=null},title={Text("¿Eliminar este fiado?")},
                                text={Text("Se eliminará definitivamente el registro de " + target.customerName + " por " + cash(target.total) + ". Úsalo solo para borrar un fiado de prueba o ingresado por error. También se actualizará el respaldo en la nube.")},
                                confirmButton={TextButton(onClick={
                                    storeCredits(credits.filterNot { it.id==target.id })
                                    creditToDelete=null
                                    notice="Registro de fiado eliminado."
                                    successSound()
                                }) { Text("Sí, eliminar") }},
                                dismissButton={TextButton(onClick={creditToDelete=null}) { Text("Cancelar") }})
                        }
                        if(cancelAccount!=null) {
                            val current=cancelAccount!!
                            AlertDialog(onDismissRequest={tapSound();cancelAccount=null},title={Text("¿Pagar toda la deuda?")},
                                text={Text("Se registrará un pago por ${cash(current.balance)} para ${current.customerName}. El saldo quedará en S/ 0.00 y la cuenta pasará al historial de cancelados.")},
                                confirmButton={TextButton(onClick={
                                    if(!isSavingTransaction){isSavingTransaction=true;tapSound()
                                     val latest=credits.firstOrNull { it.id==current.id }
                                    if(latest!=null && latest.balance>0.009) {
                                        val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date());val amount=latest.balance
                                        storeCredits(credits.map { if(it.id==latest.id) it.copy(paid=it.paid+amount,balance=0.0,payments=it.payments+CreditPayment(date,amount),cancelledAt=date) else it })
                                        notice="Pago completo registrado. ${latest.customerName}: S/ 0.00"
                                        if(latest.phoneNumber.isNotBlank()) sendWhatsApp(latest.phoneNumber,receiptText(date,latest.customerName,latest.lines,latest.total,"CANCELADO",latest.paid+amount,0.0))
                                        successSound()
                                    } else notice="Esta deuda ya está cancelada"
                                    cancelAccount=null
                                    };productSyncScope.launch { delay(700); isSavingTransaction=false }
                                },enabled=!isSavingTransaction) { Text(if(isSavingTransaction) "GUARDANDO…" else "Confirmar pago total") }},
                                dismissButton={TextButton(onClick={tapSound();cancelAccount=null}) { Text("Volver") }})
                        }
                        if(paymentAccount!=null) {
                            val current=paymentAccount!!
                            AlertDialog(onDismissRequest={tapSound();paymentAccount=null},title={Text("Registrar abono — ${current.customerName}")},
                                text={Column {
                                    Text("Saldo pendiente: ${cash(current.balance)}")
                                    OutlinedTextField(paymentAmount,{paymentAmount=it},label={Text("Monto del abono (S/)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
                                }},
                                confirmButton={TextButton(onClick={
                                    if(!isSavingTransaction){isSavingTransaction=true;tapSound()
                                     val amount=paymentAmount.replace(",",".").toDoubleOrNull();val latest=credits.firstOrNull { it.id==current.id }
                                    if(amount==null || !amount.isFinite() || amount<=0) notice="Ingresa un abono mayor que cero y válido."
                                    else if(latest==null || latest.balance<=0.009) notice="Esta deuda ya no está pendiente"
                                    else if(amount>latest.balance+0.001) notice="El abono supera la deuda pendiente"
                                    else {
                                        val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date());val newBalance=(latest.balance-amount).coerceAtLeast(0.0)
                                        storeCredits(credits.map { if(it.id==latest.id) it.copy(paid=it.paid+amount,balance=newBalance,payments=it.payments+CreditPayment(date,amount),cancelledAt=if(newBalance<=0.009) date else "") else it })
                                        notice=if(newBalance<=0.009) "¡Deuda pagada! Saldo: S/ 0.00" else "Abono registrado. Nuevo saldo: ${cash(newBalance)}"
                                        if(latest.phoneNumber.isNotBlank()) sendWhatsApp(latest.phoneNumber,receiptText(date,latest.customerName,latest.lines,latest.total,if(newBalance<=0.009) "CANCELADO" else "ABONO REGISTRADO",latest.paid+amount,newBalance))
                                        paymentAccount=null;successSound()
                                    }
                                    };productSyncScope.launch { delay(700); isSavingTransaction=false }
                                },enabled=!isSavingTransaction) { Text(if(isSavingTransaction) "GUARDANDO…" else "Guardar abono") }},
                                dismissButton={TextButton(onClick={tapSound();paymentAccount=null}) { Text("Cancelar") }})
                        }
                    }
                    5 -> {
                        val dayFormat=SimpleDateFormat("dd/MM/yyyy",Locale("es","PE")).apply { timeZone=TimeZone.getTimeZone("America/Lima") }
                        val monthFormat=SimpleDateFormat("MMMM yyyy",Locale("es","PE")).apply { timeZone=TimeZone.getTimeZone("America/Lima") }
                        val todayDate=Date(clockTick)
                        val today=dayFormat.format(todayDate)
                        fun periodKey(value:String):Int {
                            val parsed=runCatching { dayFormat.parse(value.take(10)) }.getOrNull() ?: return 0
                            val cal=java.util.Calendar.getInstance(TimeZone.getTimeZone("America/Lima"),Locale("es","PE"));cal.time=parsed
                            return cal.get(java.util.Calendar.YEAR)*1000+(cal.get(java.util.Calendar.MONTH)+1)*2+if(cal.get(java.util.Calendar.DAY_OF_MONTH)<=15) 0 else 1
                        }
                        fun periodLabel(key:Int):String {
                            val year=key/1000;val month=(key%1000)/2;val half=key%2
                            val cal=java.util.Calendar.getInstance(TimeZone.getTimeZone("America/Lima"),Locale("es","PE"));cal.set(year,month-1,1)
                            val monthName=monthFormat.format(cal.time)
                            return if(half==0) "1 al 15 de "+monthName else "16 al "+cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)+" de "+monthName
                        }
                        val currentKey=periodKey(today)
                        val periodKeys=(sales.map { periodKey(it.date) }+credits.flatMap { it.creditSales.map { x -> periodKey(x.date) } }+credits.flatMap { it.payments.map { x -> periodKey(x.date) } }+listOf(currentKey)).filter { it>0 }.distinct().sortedDescending()
                        val periodSales=sales.filter { it.voidedAt.isBlank() && periodKey(it.date)==currentKey }.sumOf { it.total }
                        val periodCredit=credits.sumOf { c -> c.creditSales.filter { periodKey(it.date)==currentKey }.sumOf { it.amount } }
                        val periodPayments=credits.sumOf { c -> c.payments.filter { periodKey(it.date)==currentKey }.sumOf { it.amount } }
                        val periodCash=periodSales+periodPayments
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            item {
                                SectionBanner("CIERRE DE CAJA QUINCENAL","Resumen automático · dos cierres al mes",miningYellow,"S/")
                                Animated3DCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("PERÍODO ACTUAL · "+periodLabel(currentKey),fontWeight=FontWeight.Bold,color=miningYellow)
                                        OutlinedButton(onClick={tapSound();announce("El dinero ingresado a caja en el período actual es S/ " + String.format(Locale.US, "%.2f", periodCash) + ". Ventas al contado S/ " + String.format(Locale.US, "%.2f", periodSales) + ". Abonos de fiados S/ " + String.format(Locale.US, "%.2f", periodPayments))},modifier=Modifier.fillMaxWidth()) { Text("🔊 ESCUCHAR TOTAL DE CAJA") }
                                        Text("DINERO INGRESADO A CAJA",style=MaterialTheme.typography.labelMedium,color=androidx.compose.ui.graphics.Color(0xFFB8BEC5))
                                        Text(cash(periodCash),style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Black,color=androidx.compose.ui.graphics.Color(0xFF34D399))
                                        HorizontalDivider()
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("Ventas al contado");Text(cash(periodSales),fontWeight=FontWeight.Bold) }
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("Abonos de fiados");Text(cash(periodPayments),fontWeight=FontWeight.Bold,color=androidx.compose.ui.graphics.Color(0xFF34D399)) }
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("Ventas fiadas");Text(cash(periodCredit),fontWeight=FontWeight.Bold,color=androidx.compose.ui.graphics.Color(0xFFFFB74D)) }
                                        HorizontalDivider()
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("VENTA TOTAL DEL PERÍODO",fontWeight=FontWeight.Bold);Text(cash(periodSales+periodCredit),fontWeight=FontWeight.Black,color=miningYellow) }
                                        Text("La aplicación registra los movimientos diariamente y consolida el cierre del 1 al 15 y del 16 al último día del mes. No crea reportes diarios.",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFFB8BEC5))
                                    }
                                }
                                Text("HISTORIAL DE CIERRES QUINCENALES",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=miningYellow)
                            }
                            items(periodKeys.filter { it!=currentKey }) { key ->
                                val paidSales=sales.filter { it.voidedAt.isBlank() && periodKey(it.date)==key }.sumOf { it.total }
                                val creditSales=credits.sumOf { c -> c.creditSales.filter { periodKey(it.date)==key }.sumOf { it.amount } }
                                val payments=credits.sumOf { c -> c.payments.filter { periodKey(it.date)==key }.sumOf { it.amount } }
                                Card(colors=CardDefaults.cardColors(containerColor=panel),modifier=Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Text(periodLabel(key),fontWeight=FontWeight.Bold,color=miningYellow)
                                        Text("Ingresó a caja: "+cash(paidSales+payments),fontWeight=FontWeight.Bold,color=androidx.compose.ui.graphics.Color(0xFF34D399))
                                        Text("Contado: "+cash(paidSales)+" · Abonos: "+cash(payments))
                                        Text("Fiado: "+cash(creditSales)+" · Venta total: "+cash(paidSales+creditSales),style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if(periodKeys.none { it!=currentKey }) item { Text("Todavía no hay cierres quincenales anteriores.",color=androidx.compose.ui.graphics.Color(0xFFB8BEC5)) }
                        }
                    }
                    6 -> {
                        SectionBanner("RESPALDO", "Protege los datos de tu tienda", androidx.compose.ui.graphics.Color(0xFF34D399), "✓")
                        Text("Respaldo automático local + nube",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text("ANUNCIOS POR VOZ",fontWeight=FontWeight.Black,color=miningYellow,style=MaterialTheme.typography.titleMedium)
                                Text("La aplicación anuncia nuevos pedidos, pedidos listos, ventas registradas y el total de Caja mientras está abierta.")
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                    Text(if(voiceEnabled) "Voz activada" else "Voz desactivada",fontWeight=FontWeight.Bold)
                                    Switch(checked=voiceEnabled,onCheckedChange={voiceEnabled=it;prefs.edit().putBoolean("voice_enabled",it).apply();if(!it)speechEngine.stop()})
                                }
                                Text("Volumen de voz")
                                Slider(value=voiceVolume,onValueChange={voiceVolume=it;prefs.edit().putFloat("voice_volume",it).apply()},valueRange=0f..1f,enabled=voiceEnabled)
                                OutlinedButton(onClick={announce("Hola. Este es el sistema de voz de Tienda San Luis. Los avisos están funcionando correctamente.")},enabled=voiceEnabled && voiceReady,modifier=Modifier.fillMaxWidth()) { Text("PROBAR VOZ") }
                                if(!voiceReady) Text("Preparando voz en español del teléfono…",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFFFFC46B))
                            }
                        }
                        Text("Cada cambio actualiza el almacenamiento local y se envía a Supabase. La nube conserva una versión numerada; una copia local antigua no puede reemplazar una versión más reciente. Al iniciar sesión en otro teléfono, los datos se recuperan desde la nube.")
                         Text(if(cloudSnapshotPending) "Estado de nube: hay cambios pendientes de sincronización." else "Estado de nube: sincronizado hasta la última revisión.")
                         if(cloudSnapshotConflict) {
                             Card(colors=CardDefaults.cardColors(containerColor=androidx.compose.ui.graphics.Color(0xFF4A3218)),modifier=Modifier.fillMaxWidth()) {
                                 Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                     Text("CONFLICTO DE VERSIONES",fontWeight=FontWeight.Bold,color=androidx.compose.ui.graphics.Color(0xFFFFC46B))
                                     Text("La nube y este teléfono tienen cambios diferentes. La aplicación pausó la sincronización para no borrar información. Primero exporta una copia de este teléfono. Luego puedes recuperar la última versión de la nube; esa acción reemplazará los datos locales.")
                                     OutlinedButton(onClick={tapSound();export.launch("TiendaSanLuis_respaldo_local.json")},modifier=Modifier.fillMaxWidth()) { Text("1. EXPORTAR COPIA DE ESTE TELÉFONO") }
                                     Button(onClick={
                                         tapSound()
                                         cloudSnapshotScope.launch {
                                             runCatching {
                                                 val latest=fetchStoreSnapshot(accessToken) ?: error("Todavía no existe un respaldo en la nube")
                                                 applyCloudSnapshot(latest.payload,latest.revision)
                                                 notice="Se recuperó la última versión de la nube."
                                             }.onFailure { notice="No se pudo recuperar la nube: ${it.message}" }
                                         }
                                     },modifier=Modifier.fillMaxWidth()) { Text("2. RECUPERAR ÚLTIMA VERSIÓN DE LA NUBE") }
                                 }
                             }
                         }
                        val backupFile=java.io.File(ctx.filesDir,"tienda_san_luis_backup.json")
                        Text(if(backupFile.exists()) "Último respaldo: ${SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date(prefs.getLong("backup_last_saved",backupFile.lastModified())))}" else "Respaldo automático aún no creado")
                         prefs.getString("backup_last_error",null)?.let { Text("Advertencia del respaldo: $it",color=androidx.compose.ui.graphics.Color(0xFFFFC46B)) }
                        Button(onClick={tapSound();writeAutomaticBackup();notice="Respaldo local actualizado correctamente."},modifier=Modifier.fillMaxWidth()) { Text("Actualizar respaldo ahora") }
                        HorizontalDivider()
                        Text("Respaldo manual",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                        Text("Puedes exportar una copia adicional o importar un archivo para recuperar los datos en otro teléfono.")
                        OutlinedButton(onClick={tapSound();export.launch("TiendaSanLuis_respaldo.json")},modifier=Modifier.fillMaxWidth()) { Text("Exportar respaldo") }
                        OutlinedButton(onClick={tapSound();import.launch(arrayOf("application/json","text/*"))},modifier=Modifier.fillMaxWidth()) { Text("Importar respaldo") }
                        Text("El respaldo local se mantiene actualizado en este teléfono. En otro teléfono, inicia sesión con Bicenta para recuperar la última versión de la nube. La exportación manual queda como protección adicional.",style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(productToDelete!=null) {
                    val target=productToDelete!!
                    AlertDialog(
                        onDismissRequest={tapSound();productToDelete=null},
                        title={Text("¿Eliminar este artículo?")},
                        text={Text("Se eliminará \"${target.name}\" del catálogo de la tienda y de la nube. Las ventas y fiados ya registrados conservarán sus datos históricos.")},
                        confirmButton={TextButton(onClick={
                            tapSound()
                            storeProducts(products.filterNot { it.id==target.id })
                            if(editId==target.id) { editId=null;name="";price="" }
                            productToDelete=null
                            notice="Eliminando artículo del catálogo..."
                            productSyncScope.launch {
                                runCatching { deleteAdminProductFromCloud(target.id,accessToken) }
                                    .onSuccess { notice="Artículo eliminado también del catálogo público." }
                                    .onFailure { notice="Se eliminó del teléfono, pero no de la nube: ${it.message}" }
                            }
                        }) { Text("Sí, eliminar") }},
                        dismissButton={TextButton(onClick={tapSound();productToDelete=null}) { Text("Cancelar") }}
                    )
                }
                if(notice.isNotBlank()) Text(notice,color=MaterialTheme.colorScheme.primary)
            }
        }
    }
}
