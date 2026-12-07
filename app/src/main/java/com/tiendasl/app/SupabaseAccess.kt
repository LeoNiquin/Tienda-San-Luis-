package com.tiendasl.app

import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val SUPABASE_URL = "https://jswbzmmfdktoujwpdqhu.supabase.co"
private const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_tJvkU5TCojM1x7YIVAHTNg_GOpealra"
private const val OWNER_EMAIL = "leoniquinproducciones@gmail.com"
private const val WHATSAPP_NUMBER = "51976246740"
private fun publicCash(value: Double) = "S/ " + String.format(java.util.Locale.US, "%.2f", value)

private fun supabaseRequest(path: String, method: String = "GET", body: JSONObject? = null, bearer: String? = null, prefer: String? = null): String {
    val connection = URL("$SUPABASE_URL$path").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("apikey", SUPABASE_PUBLISHABLE_KEY)
        connection.setRequestProperty("Accept", "application/json")
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
        if (prefer != null) connection.setRequestProperty("Prefer", prefer)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val message = runCatching {
                val error = JSONObject(response)
                error.optString("msg").ifBlank { error.optString("message") }.ifBlank { error.optString("error_description") }
            }.getOrDefault("")
            throw IllegalStateException(message.ifBlank { "Supabase respondió HTTP $code" })
        }
        return response
    } finally {
        connection.disconnect()
    }
}

private suspend fun signInSupabase(username: String, password: String): String = withContext(Dispatchers.IO) {
    require(username.trim().equals("Bicenta", ignoreCase = true)) { "El usuario administrador es Bicenta." }
    val response = supabaseRequest(
        "/auth/v1/token?grant_type=password",
        "POST",
        JSONObject().put("email", OWNER_EMAIL).put("password", password)
    )
    JSONObject(response).getString("access_token")
}

suspend fun saveAdminProductToCloud(product: Product, accessToken: String) = withContext(Dispatchers.IO) {
    val body = JSONObject()
        .put("id", product.id)
        .put("name", product.name)
        .put("price", product.price)
        .put("unit", product.unit)
        .put("category", product.category)
        .put("is_public", true)
    supabaseRequest(
        "/rest/v1/products?on_conflict=id",
        "POST",
        body,
        accessToken,
        "resolution=merge-duplicates,return=minimal"
    )
}

suspend fun deleteAdminProductFromCloud(productId: Long, accessToken: String) = withContext(Dispatchers.IO) {
    supabaseRequest("/rest/v1/products?id=eq.$productId", "DELETE", bearer = accessToken)
}


data class CloudStoreSnapshot(val revision: Long, val payload: JSONObject)

suspend fun fetchStoreSnapshot(accessToken: String): CloudStoreSnapshot? = withContext(Dispatchers.IO) {
    val response = supabaseRequest(
        "/rest/v1/store_snapshots?select=revision,payload&id=eq.1",
        bearer = accessToken
    )
    val rows = JSONArray(response)
    if (rows.length() == 0) null else {
        val row = rows.getJSONObject(0)
        CloudStoreSnapshot(row.getLong("revision"), row.getJSONObject("payload"))
    }
}

suspend fun saveStoreSnapshot(
    payload: JSONObject,
    expectedRevision: Long,
    accessToken: String
): Long = withContext(Dispatchers.IO) {
    val response = supabaseRequest(
        "/rest/v1/rpc/save_store_snapshot",
        "POST",
        JSONObject()
            .put("p_expected_revision", expectedRevision)
            .put("p_payload", payload),
        accessToken
    )
    val result = JSONObject(response)
    if (!result.optBoolean("ok", false)) {
        throw IllegalStateException(
            "La nube tiene una versión más reciente (revisión ${result.optLong("revision")}). No se sobrescribieron esos datos."
        )
    }
    result.getLong("revision")
}

suspend fun syncSaleToCloud(sale: Sale, accessToken: String) = withContext(Dispatchers.IO) {
    val lines = JSONArray().apply {
        sale.lines.forEach { line ->
            put(JSONObject().put("name", line.name).put("unit", line.unit).put("price", line.price).put("quantity", line.qty))
        }
    }
    val body = JSONObject()
        .put("id", sale.id)
        .put("sale_date", sale.date)
        .put("customer_name", sale.customerName)
        .put("phone_number", sale.phoneNumber)
        .put("total", sale.total)
        .put("lines", lines)
        .put("voided_at", sale.voidedAt)
        .put("void_reason", sale.voidReason)
        .put("source_order_id", sale.sourceOrderId ?: JSONObject.NULL)
    supabaseRequest("/rest/v1/sales?on_conflict=id", "POST", body, accessToken, "resolution=merge-duplicates,return=minimal")
}

private suspend fun fetchPublicCatalog(): List<Product> = withContext(Dispatchers.IO) {
    val response = supabaseRequest("/rest/v1/products?select=id,name,price,unit,category&is_public=eq.true&order=name.asc")
    val rows = JSONArray(response)
    (0 until rows.length()).map { i ->
        val row = rows.getJSONObject(i)
        Product(row.getLong("id"), row.getString("name"), row.getDouble("price"), row.getString("unit"), row.optString("category", "Otros"))
    }
}


private fun productPicture(name: String): String {
    val value = name.lowercase(Locale.ROOT)
    return when {
        "arroz" in value -> "🍚"
        "azucar" in value || "azúcar" in value -> "🍬"
        "fideo" in value || "pasta" in value || "tallar" in value -> "🍝"
        "aceite" in value -> "🫗"
        "leche" in value -> "🥛"
        "huevo" in value -> "🥚"
        "pan" in value -> "🍞"
        "atun" in value || "atún" in value -> "🐟"
        "sal" in value -> "🧂"
        "cafe" in value || "café" in value -> "☕"
        "galleta" in value -> "🍪"
        "papa" in value -> "🥔"
        "cebolla" in value -> "🧅"
        "tomate" in value -> "🍅"
        "pollo" in value -> "🍗"
        "jabón" in value || "jabon" in value -> "🧼"
        "detergente" in value -> "🫧"
        else -> "🛍️"
    }
}

@Composable
private fun ProductThumbnail(name: String, size: androidx.compose.ui.unit.Dp = 64.dp) {
    Surface(
        modifier = Modifier.size(size),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(productPicture(name), style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
fun SupabaseAccessScreen(onLogin: (String) -> Unit) {
    val context = LocalContext.current
    var speechReady by remember { mutableStateOf(false) }
    val duplicateAlert = remember { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85) }
    val speechEngine = remember {
        TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speechReady = true
            }
        }
    }
    DisposableEffect(speechEngine) {
        onDispose {
            speechEngine.stop()
            speechEngine.shutdown()
            duplicateAlert.release()
        }
    }
    var username by remember { mutableStateOf("Bicenta") }
    var password by remember { mutableStateOf("") }
    var showAccessDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var products by remember { mutableStateOf<List<Product>>(emptyList()) }
    var catalogSearch by remember { mutableStateOf("") }
    var selectedCatalogCategory by remember { mutableStateOf("Todas") }
    var catalogLoading by remember { mutableStateOf(true) }
    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var orderPreparedForSend by remember { mutableStateOf(false) }
    var orderSending by remember { mutableStateOf(false) }
    val orderScope = rememberCoroutineScope()
    val cart = remember { mutableStateMapOf<Long, Int>() }

    LaunchedEffect(Unit) {
        var firstLoad = true
        while (true) {
            runCatching { fetchPublicCatalog() }
                .onSuccess { products = it; if (firstLoad) message = "" }
                .onFailure { if (firstLoad) message = "No se pudo cargar el catálogo: ${it.message}" }
            if (firstLoad) catalogLoading = false
            firstLoad = false
            kotlinx.coroutines.delay(15_000)
        }
    }

    val catalogCategories = listOf("Todas") + products.map { it.category.ifBlank { "Otros" } }.distinct().sorted()
    val visibleCatalogProducts = products.filter { product ->
        val matchesName = product.name.contains(catalogSearch.trim(), ignoreCase = true)
        val matchesCategory = selectedCatalogCategory == "Todas" || product.category.equals(selectedCatalogCategory, ignoreCase = true)
        matchesName && matchesCategory
    }
    val cartProducts = products.filter { (cart[it.id] ?: 0) > 0 }
    val total = cartProducts.sumOf { it.price * (cart[it.id] ?: 0) }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFFFFD21F),
        background = androidx.compose.ui.graphics.Color(0xFF111418),
        surface = androidx.compose.ui.graphics.Color(0xFF20262D),
        onSurface = androidx.compose.ui.graphics.Color.White
    )) {
        Scaffold(containerColor = androidx.compose.ui.graphics.Color(0xFF111418)) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { showAccessDialog = true }) { Text("🔒 ACCESO", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) } }
                Text("TIENDA SAN LUIS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Text("CATÁLOGO Y PEDIDOS", fontWeight = FontWeight.Bold)
                Text("Consulta los precios, agrega tus productos al carrito y confirma tu pedido directamente en la tienda.")
                if (catalogLoading) {
                    CircularProgressIndicator()
                } else if (products.isEmpty()) {
                    Text("Todavía no hay artículos publicados. El catálogo se mostrará aquí cuando se registren los productos en la nube.")
                } else {
                    OutlinedTextField(
                        value = catalogSearch,
                        onValueChange = { catalogSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Buscar producto") },
                        placeholder = { Text("Arroz, azúcar, fideos...") }
                    )
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        catalogCategories.forEach { categoryName ->
                            FilterChip(selected = selectedCatalogCategory == categoryName, onClick = { selectedCatalogCategory = categoryName }, label = { Text(categoryName) })
                        }
                    }
                    Text("${visibleCatalogProducts.size} producto(s) encontrado(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f))
                    if (visibleCatalogProducts.isEmpty()) Text("No encontramos productos con esa búsqueda. Prueba otro nombre o categoría.")
                    visibleCatalogProducts.forEach { product ->
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProductThumbnail(product.name)
                                Column(Modifier.weight(1f)) {
                                    Text(product.name, fontWeight = FontWeight.Bold)
                                    Text("${product.unit} · ${product.category}", style = MaterialTheme.typography.bodySmall)
                                    Text(publicCash(product.price), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                                OutlinedButton(
                                    onClick = { cart[product.id] = ((cart[product.id] ?: 0) - 1).coerceAtLeast(0) },
                                    enabled = (cart[product.id] ?: 0) > 0,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) { Text("−") }
                                Text((cart[product.id] ?: 0).toString(), fontWeight = FontWeight.Bold)
                                Button(
                                    onClick = { cart[product.id] = (cart[product.id] ?: 0) + 1 },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) { Text("+") }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("MI CARRITO", fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                if (cartProducts.isEmpty()) {
                    Text("Todavía no agregaste productos.")
                } else {
                    cartProducts.forEach { product ->
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ProductThumbnail(product.name, 52.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(product.name, fontWeight = FontWeight.Bold)
                                    Text("${cart[product.id]} × ${publicCash(product.price)} = ${publicCash(product.price * (cart[product.id] ?: 0))}", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = { cart.remove(product.id) }) { Text("Quitar") }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("TOTAL DEL PEDIDO", fontWeight = FontWeight.Bold)
                        Text(publicCash(total), fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                    }
                    OutlinedTextField(value = customerName, onValueChange = { customerName = it }, label = { Text("Tu nombre completo") }, placeholder = { Text("Ej. Juan Robles") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = customerPhone, onValueChange = { customerPhone = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(16) }, label = { Text("Tu número de WhatsApp") }, placeholder = { Text("Ej. 976246740") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        val name = customerName.trim()
                        val phoneDigits = customerPhone.filter { it.isDigit() }
                        if (phoneDigits.length !in 9..15) {
                            message = "Ingresa tu número de WhatsApp para identificar tu pedido."
                        } else {
                            val detail = cartProducts.joinToString("\n") { product ->
                                "• ${product.name} — ${cart[product.id]} ${product.unit} × ${publicCash(product.price)} = ${publicCash(product.price * (cart[product.id] ?: 0))}"
                            }
                            val order = "Hola, soy $name. Mi WhatsApp es $phoneDigits. Quisiera realizar este pedido en Tienda San Luis:\n\n$detail\n\nTOTAL: ${publicCash(total)}\n\nPor favor, confirmen si pueden alistar mi pedido. Gracias."
                            val url = "https://wa.me/$WHATSAPP_NUMBER?text=${Uri.encode(order)}"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                orderPreparedForSend = true
                                message = "Cuando termines de enviar el mensaje en WhatsApp, vuelve aquí y confirma tu envío."
                            }.onFailure { message = "No se pudo abrir WhatsApp: ${it.message}" }
                        }
                    }, enabled = customerName.isNotBlank() && customerPhone.filter { it.isDigit() }.length in 9..15 && cartProducts.isNotEmpty() && !orderSending, modifier = Modifier.fillMaxWidth()) {
                        Text("ABRIR WHATSAPP PARA ENVIAR")
                    }
                    if (orderPreparedForSend) {
                        Button(onClick = { orderScope.launch {
                            orderSending = true
                            try {
                                val lines = JSONArray().apply {
                                    cartProducts.forEach { product ->
                                        put(JSONObject().put("name", product.name).put("unit", product.unit).put("price", product.price).put("quantity", cart[product.id] ?: 0))
                                    }
                                }
                                createPickupOrder(customerName.trim(), customerPhone, lines, total)
                                message = "¡Gracias! Tu pedido quedó registrado. Te responderemos a la brevedad posible."
                                orderPreparedForSend = false
                                cart.clear()
                                customerName = ""
                                customerPhone = ""
                                if (speechReady) {
                                    val preferredVoice = speechEngine.setLanguage(Locale("es", "PE"))
                                    if (preferredVoice == TextToSpeech.LANG_MISSING_DATA || preferredVoice == TextToSpeech.LANG_NOT_SUPPORTED) {
                                        speechEngine.language = Locale("es")
                                    }
                                    speechEngine.setSpeechRate(0.92f)
                                    speechEngine.speak("Gracias por realizar tu pedido en Tienda San Luis. Tu pedido ha sido recibido correctamente. En breve te atenderemos.", TextToSpeech.QUEUE_FLUSH, null, "tienda_san_luis_gracias")
                                }
                            } catch (error: DuplicatePickupOrder) {
                                duplicateAlert.startTone(ToneGenerator.TONE_PROP_NACK, 650)
                                message = if (error.orderId > 0) "ALERTA: Este número ya tiene el pedido #${error.orderId} a nombre de ${error.customer}. No se creó otro pedido." else "ALERTA: Este número ya tiene un pedido activo. No se creó otro pedido."
                            } catch (error: Exception) {
                                message = "No se pudo registrar el pedido. Verifica tu conexión e inténtalo de nuevo: ${error.message}"
                            } finally {
                                orderSending = false
                            }
                        } }, enabled = !orderSending, modifier = Modifier.fillMaxWidth()) {
                            Text(if (orderSending) "REGISTRANDO..." else "YA ENVIÉ MI PEDIDO POR WHATSAPP")
                        }
                    }
                    Text("Primero envía el pedido por WhatsApp. Después vuelve aquí y confirma para que aparezca en la administración.", style = MaterialTheme.typography.bodySmall)
                }

                Text("El catálogo y los pedidos son públicos. Para administrar la tienda, utiliza el botón ACCESO de la esquina superior.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))

            }
        }
        if (showAccessDialog) {
            AlertDialog(
                onDismissRequest = { if (!busy) showAccessDialog = false },
                title = { Text("ACCESO A TIENDA SAN LUIS", fontWeight = FontWeight.Black) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Ingresa tus credenciales para administrar la tienda.")
                        OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Contraseña") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = { Button(onClick = { busy = true; message = "" }, enabled = !busy && username.isNotBlank() && password.isNotBlank()) { Text(if (busy) "CONECTANDO..." else "INGRESAR") } },
                dismissButton = { TextButton(onClick = { showAccessDialog = false; password = ""; message = "" }, enabled = !busy) { Text("CANCELAR") } }
            )
        }
        LaunchedEffect(busy) {
            if (busy) {
                try {
                    val token = signInSupabase(username, password)
                    onLogin(token)
                    showAccessDialog = false
                } catch (error: Exception) {
                    message = error.message ?: "No se pudo iniciar sesión."
                } finally {
                    busy = false
                }
            }
        }
    }
}
