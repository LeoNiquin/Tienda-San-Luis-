package com.tiendasl.app

import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.*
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

private fun supabaseRequest(path: String, method: String = "GET", body: JSONObject? = null, bearer: String? = null): String {
    val connection = URL("$SUPABASE_URL$path").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("apikey", SUPABASE_PUBLISHABLE_KEY)
        connection.setRequestProperty("Accept", "application/json")
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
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

private suspend fun fetchPublicCatalog(): List<Product> = withContext(Dispatchers.IO) {
    val response = supabaseRequest("/rest/v1/products?select=id,name,price,unit,category&is_public=eq.true&order=name.asc")
    val rows = JSONArray(response)
    (0 until rows.length()).map { i ->
        val row = rows.getJSONObject(i)
        Product(row.getLong("id"), row.getString("name"), row.getDouble("price"), row.getString("unit"), row.optString("category", "Otros"))
    }
}

@Composable
fun SupabaseAccessScreen(onLogin: (String) -> Unit) {
    val context = LocalContext.current
    var speechReady by remember { mutableStateOf(false) }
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
        }
    }
    var username by remember { mutableStateOf("Bicenta") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var products by remember { mutableStateOf<List<Product>>(emptyList()) }
    var catalogLoading by remember { mutableStateOf(true) }
    var customerName by remember { mutableStateOf("") }
    val cart = remember { mutableStateMapOf<Long, Int>() }

    LaunchedEffect(Unit) {
        runCatching { fetchPublicCatalog() }
            .onSuccess { products = it }
            .onFailure { message = "No se pudo cargar el catálogo: ${it.message}" }
        catalogLoading = false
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
                Text("TIENDA SAN LUIS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Text("CATÁLOGO Y PEDIDOS", fontWeight = FontWeight.Bold)
                Text("Consulta los precios, agrega tus productos al carrito y envía tu pedido por WhatsApp.")
                if (catalogLoading) {
                    CircularProgressIndicator()
                } else if (products.isEmpty()) {
                    Text("Todavía no hay artículos publicados. El catálogo se mostrará aquí cuando se registren los productos en la nube.")
                } else {
                    products.forEach { product ->
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(product.name, fontWeight = FontWeight.Bold)
                                Text("${cart[product.id]} × ${publicCash(product.price)} = ${publicCash(product.price * (cart[product.id] ?: 0))}", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { cart.remove(product.id) }) { Text("Quitar") }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("TOTAL DEL PEDIDO", fontWeight = FontWeight.Bold)
                        Text(publicCash(total), fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                    }
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text("Tu nombre completo") },
                        placeholder = { Text("Ej. Juan Robles") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val name = customerName.trim()
                            val detail = cartProducts.joinToString("\n") { product ->
                                "• ${product.name} — ${cart[product.id]} ${product.unit} × ${publicCash(product.price)} = ${publicCash(product.price * (cart[product.id] ?: 0))}"
                            }
                            val order = "Hola, soy $name. Quisiera realizar este pedido en Tienda San Luis:\n\n$detail\n\nTOTAL: ${publicCash(total)}\n\nPor favor, confirmen si pueden alistar mi pedido. Gracias."
                            val url = "https://wa.me/$WHATSAPP_NUMBER?text=${Uri.encode(order)}"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                if (speechReady) {
                                    speechEngine.language = Locale("es", "PE")
                                    speechEngine.setSpeechRate(0.94f)
                                    speechEngine.speak(
                                        "Gracias por elegir Tienda San Luis. Para completar tu pedido, confirma el envío por WhatsApp. Te responderemos a la brevedad posible. También puedes acercarte a nuestra tienda para recogerlo. Muchas gracias por tu preferencia.",
                                        TextToSpeech.QUEUE_FLUSH,
                                        null,
                                        "tienda_san_luis_gracias"
                                    )
                                }
                            }.onFailure {
                                message = "No se pudo abrir WhatsApp: ${it.message}"
                            }
                        },
                        enabled = customerName.isNotBlank() && cartProducts.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ENVIAR PEDIDO POR WHATSAPP") }
                    Text("Antes de abrir WhatsApp debes escribir tu nombre. El pedido se enviará al +51 976 246 740 cuando confirmes el envío en WhatsApp.", style = MaterialTheme.typography.bodySmall)
                }

                HorizontalDivider()
                Text("ACCESO DEL ADMINISTRADOR", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Contraseña") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = { busy = true; message = "" },
                    enabled = !busy && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "CONECTANDO..." else "INGRESAR A MI TIENDA") }
                LaunchedEffect(busy) {
                    if (busy) {
                        try {
                            val token = signInSupabase(username, password)
                            onLogin(token)
                        } catch (error: Exception) {
                            message = error.message ?: "No se pudo iniciar sesión."
                        } finally {
                            busy = false
                        }
                    }
                }
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                Text("El catálogo y los pedidos son públicos. Las ventas, clientes, fiados, pagos y caja solo aparecen al ingresar como administrador.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
        }
    }
}
