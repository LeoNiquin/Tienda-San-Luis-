package com.tiendasl.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val SUPABASE_URL = "https://jswbzmmfdktoujwpdqhu.supabase.co"
private const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_tJvkU5TCojM1x7YIVAHTNg_GOpealra"
private const val OWNER_EMAIL = "leoniquinproducciones@gmail.com"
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
    var username by remember { mutableStateOf("Bicenta") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var products by remember { mutableStateOf<List<Product>>(emptyList()) }
    var catalogLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        runCatching { fetchPublicCatalog() }
            .onSuccess { products = it }
            .onFailure { message = "No se pudo cargar el catálogo: ${it.message}" }
        catalogLoading = false
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFFFFD21F),
        background = androidx.compose.ui.graphics.Color(0xFF111418),
        surface = androidx.compose.ui.graphics.Color(0xFF20262D),
        onSurface = androidx.compose.ui.graphics.Color.White
    )) {
        Scaffold(containerColor = androidx.compose.ui.graphics.Color(0xFF111418)) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("TIENDA SAN LUIS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Text("CATÁLOGO PÚBLICO", fontWeight = FontWeight.Bold)
                Text("Consulta los artículos y precios. Para administrar la tienda, inicia sesión.")
                if (catalogLoading) {
                    CircularProgressIndicator()
                } else if (products.isEmpty()) {
                    Text("Todavía no hay artículos publicados en el catálogo de la nube.")
                } else {
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(products, key = { it.id }) { product ->
                            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(product.name, fontWeight = FontWeight.Bold)
                                        Text("${product.unit} · ${product.category}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(publicCash(product.price), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text("INGRESO DEL ADMINISTRADOR", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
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
                Text("Los datos privados requieren iniciar sesión.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
        }
    }
}
