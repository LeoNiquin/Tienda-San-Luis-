package com.tiendasl.app

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val ORDERS_SUPABASE_URL = "https://jswbzmmfdktoujwpdqhu.supabase.co"
private const val ORDERS_SUPABASE_KEY = "sb_publishable_tJvkU5TCojM1x7YIVAHTNg_GOpealra"
data class PickupOrder(val id: Long, val customerName: String, val phone: String, val lines: JSONArray, val prepared: JSONArray, val total: Double, val status: String, val createdAt: String)
class DuplicatePickupOrder(val orderId: Long, val customer: String) : Exception("Este cliente ya tiene un pedido activo.")

private fun ordersRequest(path: String, method: String = "GET", body: JSONObject? = null, token: String? = null, prefer: String? = null): String {
    val connection = URL("$ORDERS_SUPABASE_URL$path").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("apikey", ORDERS_SUPABASE_KEY)
        connection.setRequestProperty("Accept", "application/json")
        if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) { connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json"); connection.setRequestProperty("Prefer", prefer ?: "return=representation"); connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) } }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("HTTP $code: $response")
        return response
    } finally { connection.disconnect() }
}

suspend fun createPickupOrder(customer: String, phone: String, lines: JSONArray, total: Double): Unit = withContext(Dispatchers.IO) {
    val normalized = phone.filter { it.isDigit() }.let { if (it.length == 9) "51$it" else it }
    require(normalized.length in 11..15) { "Ingresa un número de celular válido." }
    val body = JSONObject().put("customer_name", customer.trim()).put("phone_number", normalized).put("lines", lines).put("prepared_lines", JSONArray()).put("total", total).put("status", "pending")
    try { ordersRequest("/rest/v1/orders", "POST", body, prefer = "return=minimal"); Unit }
    catch (error: Exception) { if (error.message.orEmpty().contains("23505") || error.message.orEmpty().contains("duplicate", true)) throw DuplicatePickupOrder(-1, customer); throw error }
}

private suspend fun fetchPickupOrders(token: String): List<PickupOrder> = withContext(Dispatchers.IO) {
    val rows = JSONArray(ordersRequest("/rest/v1/orders?select=id,customer_name,phone_number,lines,prepared_lines,total,status,created_at&status=neq.delivered_paid&order=created_at.asc", token = token))
    (0 until rows.length()).map { i -> val o = rows.getJSONObject(i); PickupOrder(o.getLong("id"), o.getString("customer_name"), o.optString("phone_number"), o.optJSONArray("lines") ?: JSONArray(), o.optJSONArray("prepared_lines") ?: JSONArray(), o.getDouble("total"), o.getString("status"), o.optString("created_at")) }
}

private suspend fun deletePickupOrder(orderId: Long, token: String) = withContext(Dispatchers.IO) {
    ordersRequest("/rest/v1/orders?id=eq.$orderId", "DELETE", token = token)
}

private suspend fun updatePickupOrder(order: PickupOrder, token: String, status: String = order.status, prepared: JSONArray = order.prepared) = withContext(Dispatchers.IO) {
    val body = JSONObject().put("status", status).put("prepared_lines", prepared)
    ordersRequest("/rest/v1/orders?id=eq.${order.id}", "PATCH", body, token)
}

@Composable
fun PickupOrdersAdminScreen(accessToken: String, onOrderPaid: (PickupOrder) -> Unit) {
    var orders by remember { mutableStateOf<List<PickupOrder>>(emptyList()) }
    var message by remember { mutableStateOf("Cargando pedidos...") }
    var busy by remember { mutableStateOf(false) }
    var orderToDelete by remember { mutableStateOf<PickupOrder?>(null) }
    var speechReady by remember { mutableStateOf(false) }
    var firstLoad by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("tienda_san_luis", Context.MODE_PRIVATE) }
    val speechEngine = remember {
        TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) speechReady = true
        }
    }
    val scope = rememberCoroutineScope()
    fun announce(text: String) {
        if (speechReady && prefs.getBoolean("voice_enabled", true)) {
            speechEngine.language = Locale("es", "PE")
            speechEngine.setSpeechRate(0.94f)
            speechEngine.speak(text, TextToSpeech.QUEUE_ADD, null, "pedido_${System.currentTimeMillis()}")
        }
    }
    DisposableEffect(speechEngine) {
        onDispose { speechEngine.stop(); speechEngine.shutdown() }
    }
    suspend fun refresh() {
        busy = true
        runCatching { fetchPickupOrders(accessToken) }.onSuccess { fresh ->
            if (!firstLoad && prefs.getBoolean("voice_enabled", true)) {
                val previous = orders.associateBy { it.id }
                fresh.forEach { order ->
                    val old = previous[order.id]
                    if (old == null) announce("Atención. Ha llegado un nuevo pedido de ${order.customerName}. Total ${String.format(Locale.US, "%.2f", order.total)} soles.")
                    else if (old.status != "ready" && order.status == "ready") announce("El pedido de ${order.customerName} está listo para recoger.")
                }
            }
            orders = fresh
            message = if (fresh.isEmpty()) "No hay pedidos pendientes." else ""
            firstLoad = false
        }.onFailure { message = "No se pudieron cargar los pedidos: ${it.message}" }
        busy = false
    }
    LaunchedEffect(accessToken) {
        firstLoad = true
        refresh()
        while (true) { kotlinx.coroutines.delay(15000); refresh() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("PEDIDOS PARA RECOGER", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
        Text("Marca cada producto conforme lo prepares. El pedido solo pasa a venta cuando se entrega y cobra. Los pedidos se actualizan automáticamente mientras esta pantalla está abierta.")
        OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !busy) { Text(if (busy) "Actualizando..." else "Actualizar pedidos") }
        if (message.isNotBlank()) Text(message)
        orders.forEach { order ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pedido #${order.id} · ${order.customerName}", fontWeight = FontWeight.Bold)
                    Text("Celular: ${order.phone} · ${order.status}")
                    Text("Total: S/ ${String.format(Locale.US, "%.2f", order.total)}")
                    val checked = (0 until order.lines.length()).map { order.prepared.optBoolean(it, false) }
                    (0 until order.lines.length()).forEach { index ->
                        val line = order.lines.getJSONObject(index)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${line.optString("name")} · ${line.optString("quantity")} ${line.optString("unit")}", modifier = Modifier.weight(1f))
                            Checkbox(checked = checked[index], onCheckedChange = { value ->
                                val updated = JSONArray()
                                checked.forEachIndexed { j, old -> updated.put(if (j == index) value else old) }
                                scope.launch { runCatching { updatePickupOrder(order, accessToken, prepared = updated) }.onSuccess { refresh() }.onFailure { message = "No se pudo guardar la preparación: ${it.message}" } }
                            })
                        }
                    }
                    val doneCount = checked.count { it }
                    Text("Preparados: $doneCount / ${order.lines.length()}")
                    if (order.status == "pending") Button(onClick = { scope.launch { runCatching { updatePickupOrder(order, accessToken, status = "preparing") }.onSuccess { refresh() }.onFailure { message = it.message ?: "Error" } } }) { Text("Comenzar preparación") }
                    if (doneCount == order.lines.length() && order.status != "ready") Button(onClick = { scope.launch { runCatching { updatePickupOrder(order, accessToken, status = "ready") }.onSuccess { refresh() }.onFailure { message = it.message ?: "Error" } } }) { Text("Marcar listo para recoger") }
                    if (order.status == "ready") Button(onClick = { scope.launch { runCatching { updatePickupOrder(order, accessToken, status = "delivered_paid") }.onSuccess { refresh(); onOrderPaid(order) }.onFailure { message = it.message ?: "Error" } } }) { Text("Confirmar entregado y pagado") }
                    OutlinedButton(onClick = { orderToDelete = order }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("ELIMINAR PEDIDO") }
                }
            }
        }
    }
    if (orderToDelete != null) {
        val target = orderToDelete!!
        AlertDialog(
            onDismissRequest = { orderToDelete = null },
            title = { Text("¿Eliminar pedido #${target.id}?") },
            text = { Text("Se eliminará definitivamente este pedido de prueba o incompleto y dejará de aparecer en Administración. Esta acción no registra una venta.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        busy = true
                        runCatching { deletePickupOrder(target.id, accessToken) }
                            .onSuccess { orderToDelete = null; refresh(); message = "Pedido #${target.id} eliminado." }
                            .onFailure { message = "No se pudo eliminar el pedido: ${it.message}" }
                        busy = false
                    }
                }, enabled = !busy) { Text("Sí, eliminar") }
            },
            dismissButton = { TextButton(onClick = { orderToDelete = null }) { Text("Cancelar") } }
        )
    }
}
