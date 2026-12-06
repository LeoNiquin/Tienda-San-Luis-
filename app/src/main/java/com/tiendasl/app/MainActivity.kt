package com.tiendasl.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Product(val id: Long, val name: String, val price: Double, val unit: String, val category: String = "Otros")
data class Customer(val id: Long, val name: String, val phone: String = "", val canCredit: Boolean = true)
data class Line(val name: String, val unit: String, val price: Double, val qty: Double, val productId: Long? = null) { val subtotal get() = price * qty }
data class Sale(val date: String, val lines: List<Line>, val total: Double, val customerName: String = "Cliente no especificado", val phoneNumber: String = "")
data class CreditPayment(val date: String, val amount: Double)
data class CreditAccount(val id: Long, val customerName: String, val date: String, val lines: List<Line>, val total: Double, val paid: Double, val balance: Double, val payments: List<CreditPayment> = emptyList(), val phoneNumber: String = "")


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TiendaApp(this) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TiendaApp(ctx: Context) {
    val sound = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 55) }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    fun tapSound() { sound.startTone(ToneGenerator.TONE_PROP_BEEP, 85) }
    fun successSound() { sound.startTone(ToneGenerator.TONE_PROP_ACK, 150) }
    val prefs = remember { ctx.getSharedPreferences("tienda_san_luis", Context.MODE_PRIVATE) }
    fun readProducts(): List<Product> = runCatching {
        val a = JSONArray(prefs.getString("products", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Product(it.getLong("id"), it.getString("name"), it.getDouble("price"), it.getString("unit"), it.optString("category", "Otros")) } }
    }.getOrDefault(emptyList())
    fun readSales(): List<Sale> = runCatching {
        val a = JSONArray(prefs.getString("sales", "[]"))
        (0 until a.length()).map { i ->
            val o=a.getJSONObject(i); val ls=o.getJSONArray("lines")
            val lines=(0 until ls.length()).map { j -> ls.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } }
            Sale(o.getString("date"),lines,o.getDouble("total"),o.optString("customerName","Cliente no especificado"),o.optString("phoneNumber",""))
        }
    }.getOrDefault(emptyList())
    fun readCustomers(): List<Customer> = runCatching { val a=JSONArray(prefs.getString("customers","[]")); (0 until a.length()).map { i -> a.getJSONObject(i).let { Customer(it.getLong("id"),it.getString("name"),it.optString("phone",""),it.optBoolean("canCredit",true)) } } }.getOrDefault(emptyList())
    // Mantiene un único respaldo automático: cada guardado reemplaza el archivo anterior.
    fun writeAutomaticBackup() {
        runCatching {
            val root=JSONObject()
                .put("backupVersion",1)
                .put("savedAt",System.currentTimeMillis())
                .put("products",JSONArray(prefs.getString("products","[]")))
                .put("sales",JSONArray(prefs.getString("sales","[]")))
                .put("credits",JSONArray(prefs.getString("credits","[]")))
                .put("customers",JSONArray(prefs.getString("customers","[]")))
            val target=java.io.File(ctx.filesDir,"tienda_san_luis_backup.json")
            val temp=java.io.File(ctx.filesDir,"tienda_san_luis_backup.tmp")
            temp.writeText(root.toString(),Charsets.UTF_8)
            if(target.exists() && !target.delete()) error("No se pudo reemplazar el respaldo anterior")
            if(!temp.renameTo(target)) {
                temp.copyTo(target,overwrite=true)
                temp.delete()
            }
            prefs.edit().putLong("backup_last_saved",System.currentTimeMillis()).apply()
        }.onFailure {
            prefs.edit().putString("backup_last_error",it.message ?: "Error de respaldo").apply()
        }
    }

    fun readCredits(): List<CreditAccount> = runCatching {
        val a=JSONArray(prefs.getString("credits","[]"))
        (0 until a.length()).map { i ->
            val o=a.getJSONObject(i); val ls=o.getJSONArray("lines"); val ps=o.optJSONArray("payments") ?: JSONArray()
            val lines=(0 until ls.length()).map { j -> ls.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } }
            val payments=(0 until ps.length()).map { j -> ps.getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } }
            CreditAccount(o.getLong("id"),o.getString("customerName"),o.getString("date"),lines,o.getDouble("total"),o.getDouble("paid"),o.getDouble("balance"),payments,o.optString("phoneNumber",""))
        }
    }.getOrDefault(emptyList())
    var credits by remember { mutableStateOf(readCredits()) }
    var customers by remember { mutableStateOf(readCustomers()) }
    var customerFormName by remember { mutableStateOf("") }
    var customerFormPhone by remember { mutableStateOf("") }
    var customerCanCredit by remember { mutableStateOf(true) }
    var customerSearch by remember { mutableStateOf("") }
    var paymentAccount by remember { mutableStateOf<CreditAccount?>(null) }
    var paymentAmount by remember { mutableStateOf("") }
    var products by remember { mutableStateOf(readProducts()) }
    var sales by remember { mutableStateOf(readSales()) }
    var page by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("kg") }
    val categories = listOf("Abarrotes","Bebidas","Lácteos","Limpieza","Snacks","Frutas y verduras","Otros")
    var category by remember { mutableStateOf("Abarrotes") }
    var searchText by remember { mutableStateOf("") }
    var filterCategory by remember { mutableStateOf("Todas") }
    var editId by remember { mutableStateOf<Long?>(null) }
    var chosen by remember { mutableStateOf<Product?>(null) }
    var qty by remember { mutableStateOf("1") }
    var cart by remember { mutableStateOf(listOf<Line>()) }
    var received by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val total=cart.sumOf { it.subtotal }
    LaunchedEffect(Unit) { writeAutomaticBackup() }

    fun storeProducts(v: List<Product>) {
        products=v
        // Solo se actualiza el carrito abierto. Ventas y fiados guardados son
        // comprobantes históricos: sus nombres, unidades y precios no se recalculan.
        cart=cart.mapNotNull { line ->
            val current=line.productId?.let { id -> v.firstOrNull { it.id==id } }
            if(line.productId!=null && current==null) null
            else if(current!=null) line.copy(name=current.name,unit=current.unit,price=current.price)
            else line
        }
        prefs.edit().putString("products", JSONArray().apply { v.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("price",it.price).put("unit",it.unit).put("category",it.category)) } }.toString()).apply()
        writeAutomaticBackup()
    }
    fun storeSales(v: List<Sale>) { sales=v; prefs.edit().putString("sales", JSONArray().apply { v.forEach { s -> put(JSONObject().put("date",s.date).put("customerName",s.customerName).put("phoneNumber",s.phoneNumber).put("total",s.total).put("lines",JSONArray().apply { s.lines.forEach { put(JSONObject().put("name",it.name).put("unit",it.unit).put("price",it.price).put("qty",it.qty)) } })) } }.toString()).apply(); writeAutomaticBackup() }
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
    fun storeCustomers(v: List<Customer>) { customers=v; prefs.edit().putString("customers",JSONArray().apply { v.forEach { c -> put(JSONObject().put("id",c.id).put("name",c.name).put("phone",c.phone).put("canCredit",c.canCredit)) } }.toString()).apply(); writeAutomaticBackup() }
    fun storeCredits(v: List<CreditAccount>) {
        credits=v
        prefs.edit().putString("credits",JSONArray().apply { v.forEach { c ->
            put(JSONObject().put("id",c.id).put("customerName",c.customerName).put("phoneNumber",c.phoneNumber).put("date",c.date).put("total",c.total).put("paid",c.paid).put("balance",c.balance)
                .put("lines",JSONArray().apply { c.lines.forEach { put(JSONObject().put("name",it.name).put("unit",it.unit).put("price",it.price).put("qty",it.qty)) } })
                .put("payments",JSONArray().apply { c.payments.forEach { put(JSONObject().put("date",it.date).put("amount",it.amount)) } }))
        } }.toString()).apply()
        writeAutomaticBackup()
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
            val restored=(0 until sa.length()).map { i -> sa.getJSONObject(i).let { o -> val a=o.getJSONArray("lines"); Sale(o.getString("date"),(0 until a.length()).map { j -> a.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } },o.getDouble("total"),o.optString("customerName","Cliente no especificado"),o.optString("phoneNumber","")) } }
            storeSales(restored)
            val ca=root.optJSONArray("credits") ?: JSONArray()
            val restoredCredits=(0 until ca.length()).map { i -> ca.getJSONObject(i).let { o ->
                val la=o.getJSONArray("lines"); val pa=o.optJSONArray("payments") ?: JSONArray()
                CreditAccount(o.getLong("id"),o.getString("customerName"),o.getString("date"),
                    (0 until la.length()).map { j -> la.getJSONObject(j).let { Line(it.getString("name"),it.getString("unit"),it.getDouble("price"),it.getDouble("qty")) } },
                    o.getDouble("total"),o.getDouble("paid"),o.getDouble("balance"),
                    (0 until pa.length()).map { j -> pa.getJSONObject(j).let { CreditPayment(it.getString("date"),it.getDouble("amount")) } },o.optString("phoneNumber",""))
            } }
            storeCredits(restoredCredits)
            val restoredCustomers=(0 until customerArray.length()).map { i -> customerArray.getJSONObject(i).let { o -> Customer(o.getLong("id"),o.getString("name"),o.optString("phone",""),o.optBoolean("canCredit",true)) } }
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
                colors=TopAppBarDefaults.topAppBarColors(containerColor=coal)
            ) },
            bottomBar={ NavigationBar(containerColor=panel,contentColor=miningYellow) {
                listOf("Artículos","Precios","Calculadora","Ventas","Fiados","Respaldo").forEachIndexed { i,t ->
                    NavigationBarItem(selected=page==i,onClick={tapSound();page=i},icon={},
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
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal=16.dp, vertical=14.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                when(page) {
                    0 -> {
                        SectionBanner("ARTÍCULOS", "Gestiona tu inventario", androidx.compose.ui.graphics.Color(0xFFFFC928), "◆")
                        Text(if(editId==null) "Agregar artículo" else "Editar artículo",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        OutlinedTextField(name,{name=it},label={Text("Nombre")},modifier=Modifier.fillMaxWidth())
                        OutlinedTextField(price,{price=it},label={Text("Precio en soles")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
                        var expanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded,{expanded=!expanded}) {
                            OutlinedTextField(unit,{},readOnly=true,label={Text("Unidad / presentación")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(expanded,{expanded=false}) { listOf("kg","g","unidad","bolsa","botella","paquete","litro","4 kg","docena").forEach { u -> DropdownMenuItem(text={Text(u)},onClick={unit=u;expanded=false}) } }
                        }
                        var categoryExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(categoryExpanded,{categoryExpanded=!categoryExpanded}) {
                            OutlinedTextField(category,{},readOnly=true,label={Text("Categoría")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(categoryExpanded,{categoryExpanded=false}) { categories.forEach { c -> DropdownMenuItem(text={Text(c)},onClick={category=c;categoryExpanded=false}) } }
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Button(onClick={
                                tapSound()
                                val p=price.replace(",",".").toDoubleOrNull()
                                if(name.isBlank()||p==null||p<0) notice="Completa nombre y precio válido"
                                else { successSound(); val id=editId ?: System.currentTimeMillis(); storeProducts(if(editId==null) products+Product(id,name.trim(),p,unit,category) else products.map { if(it.id==id) Product(id,name.trim(),p,unit,category) else it }); name="";price="";unit="kg";category="Abarrotes";editId=null;notice="Artículo guardado; lista y calculadora actualizadas" }
                            }) { Text(if(editId==null) "Guardar artículo" else "Actualizar precio") }
                            OutlinedButton(onClick={name="";price="";unit="kg";category="Abarrotes";editId=null}) { Text("Limpiar") }
                        }
                        Text("Registrados: ${products.size}",fontWeight=FontWeight.Bold)
                        OutlinedTextField(searchText,{searchText=it},label={Text("Buscar artículo")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        var filterExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(filterExpanded,{filterExpanded=!filterExpanded}) {
                            OutlinedTextField(filterCategory,{},readOnly=true,label={Text("Filtrar categoría")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(filterExpanded,{filterExpanded=false}) { (listOf("Todas")+categories).forEach { c -> DropdownMenuItem(text={Text(c)},onClick={filterCategory=c;filterExpanded=false}) } }
                        }
                        val visibleProducts=products.filter { it.name.contains(searchText,true) && (filterCategory=="Todas" || it.category==filterCategory) }
                        LazyColumn {
                            items(visibleProducts, key = { it.id }) { p ->
                                ListItem(
                                    headlineContent = { Text(p.name) },
                                    supportingContent = { Text("${cash(p.price)} / ${p.unit} · ${p.category}") },
                                    trailingContent = {
                                        Row {
                                            TextButton(onClick = {
                                                editId = p.id
                                                name = p.name
                                                price = num(p.price)
                                                unit = p.unit
                                                category = p.category
                                            }) { Text("Editar") }
                                            TextButton(onClick = {
                                                storeProducts(products.filterNot { it.id == p.id })
                                                if (editId == p.id) {
                                                    editId = null
                                                    name = ""
                                                    price = ""
                                                }
                                                notice = "Artículo eliminado"
                                            }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                                        }
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                    1 -> {
                        SectionBanner("LISTA DE PRECIOS", "Consulta rápida de tus productos", androidx.compose.ui.graphics.Color(0xFF38BDF8), "S/")
                        Text("Lista de precios",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        OutlinedTextField(searchText,{searchText=it},label={Text("Buscar artículo")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        var priceFilterExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(priceFilterExpanded,{priceFilterExpanded=!priceFilterExpanded}) {
                            OutlinedTextField(filterCategory,{},readOnly=true,label={Text("Categoría")},modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(priceFilterExpanded,{priceFilterExpanded=false}) { (listOf("Todas")+categories).forEach { c -> DropdownMenuItem(text={Text(c)},onClick={filterCategory=c;priceFilterExpanded=false}) } }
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
                        SectionBanner("CALCULADORA", "Calcula cantidades y totales", androidx.compose.ui.graphics.Color(0xFFB58BFF), "＋")
                        Text("Calculadora de compras",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        OutlinedTextField(customerName,{customerName=it},label={Text("Nombre del cliente (ej. Juan)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        OutlinedTextField(phoneNumber,{phoneNumber=it.filter { ch -> ch.isDigit() || ch=='+' }.take(16)},label={Text("WhatsApp del cliente (9 dígitos)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),modifier=Modifier.fillMaxWidth(),singleLine=true)
                        var expanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded,{expanded=!expanded}) {
                            OutlinedTextField(chosen?.let { "${it.name} — ${cash(products.firstOrNull { p -> p.id==it.id }?.price ?: it.price)} / ${it.unit}" } ?: "Elegir producto",{},readOnly=true,modifier=Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(expanded,{expanded=false}) { products.forEach { p -> DropdownMenuItem(text={Text("${p.name} — ${cash(p.price)} / ${p.unit}")},onClick={chosen=p;expanded=false}) } }
                        }
                        OutlinedTextField(qty,{qty=it},label={Text("Cantidad: 1, 0.5 (medio), 0.25 (cuarto)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
                        Button(onClick={ tapSound(); val p=chosen;val q=qty.replace(",",".").toDoubleOrNull();if(p==null||q==null||q<=0) notice="Elige producto y cantidad válida" else { val latest=products.firstOrNull { it.id==p.id } ?: p;cart=cart+Line(latest.name,latest.unit,latest.price,q,latest.id);chosen=null;qty="1" } },modifier=Modifier.fillMaxWidth()) { Text("Agregar a la compra") }
                        LazyColumn(Modifier.weight(1f)) { items(cart) { l -> ListItem(headlineContent={Text(l.name)},supportingContent={Text("${num(l.qty)} × ${cash(l.price)}")},trailingContent={Text(cash(l.subtotal),fontWeight=FontWeight.Bold)}) } } 
                        Text("TOTAL: ${cash(total)}",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black)
                        OutlinedTextField(received,{received=it},label={Text("Dinero recibido (opcional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
                        received.replace(",",".").toDoubleOrNull()?.let { Text(if(it>=total) "Vuelto: ${cash(it-total)}" else "Falta: ${cash(total-it)}") }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
                            Button(onClick={successSound();if(cart.isEmpty()) notice="Agrega productos" else { val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date());storeSales(listOf(Sale(date,cart,total,customerName.trim().ifBlank { "Cliente no especificado" },phoneNumber))+sales);val receipt=receiptText(date,customerName.trim().ifBlank { "Cliente no especificado" },cart,total,"PAGADO",total,0.0);val destination=phoneNumber;cart=emptyList();received="";customerName="";phoneNumber="";notice="Venta guardada. Abriendo WhatsApp";if(destination.isNotBlank()) sendWhatsApp(destination,receipt) else notice="Venta guardada. Ingresa WhatsApp para enviar la boleta" }},enabled=cart.isNotEmpty(),modifier=Modifier.weight(1f)) { Text("Guardar venta") }
                            OutlinedButton(onClick={
                                tapSound()
                                val paid=received.replace(",",".").toDoubleOrNull() ?: 0.0
                                if(cart.isEmpty()) notice="Agrega productos"
                                else if(customerName.isBlank()) notice="Escribe el nombre del cliente para registrar el fiado"
                                else if(customers.firstOrNull { c -> if(phoneNumber.isNotBlank() && c.phone.isNotBlank()) c.phone.filter(Char::isDigit)==phoneNumber.filter(Char::isDigit) else c.name.trim().equals(customerName.trim(),ignoreCase=true) } == null) notice="Registra primero al cliente en Fiados y autoriza si puede fiar"
                                else if(customers.firstOrNull { c -> if(phoneNumber.isNotBlank() && c.phone.isNotBlank()) c.phone.filter(Char::isDigit)==phoneNumber.filter(Char::isDigit) else c.name.trim().equals(customerName.trim(),ignoreCase=true) }?.canCredit == false) notice="Este cliente no está autorizado para comprar fiado"
                                else if(paid<0 || paid>total) notice="El abono debe estar entre S/ 0.00 y el total"
                                else {
                                    val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date())
                                    val existing=credits.firstOrNull { old ->
                                        if(phoneNumber.isNotBlank() && old.phoneNumber.isNotBlank()) old.phoneNumber.filter(Char::isDigit)==phoneNumber.filter(Char::isDigit)
                                        else old.customerName.trim().equals(customerName.trim(),ignoreCase=true)
                                    }
                                    // Congela cada artículo con el precio vigente al momento del fiado.
                                    // Se elimina productId para impedir que futuras ediciones del catálogo
                                    // puedan vincular o modificar este registro histórico.
                                    val creditLines=cart.map { it.copy(productId=null) }
                                    val account=if(existing!=null) existing.copy(
                                        customerName=customerName.trim(),
                                        date=date,
                                        lines=existing.lines+creditLines,
                                        total=existing.total+total,
                                        paid=existing.paid+paid,
                                        balance=existing.balance+(total-paid),
                                        payments=existing.payments+(if(paid>0) listOf(CreditPayment(date,paid)) else emptyList()),
                                        phoneNumber=phoneNumber.ifBlank { existing.phoneNumber }
                                    ) else CreditAccount(System.currentTimeMillis(),customerName.trim(),date,creditLines,total,paid,total-paid,if(paid>0) listOf(CreditPayment(date,paid)) else emptyList(),phoneNumber)
                                    val updatedCredits=if(existing!=null) credits.map { if(it.id==existing.id) account else it } else listOf(account)+credits
                                    storeCredits(updatedCredits);val receipt=receiptText(date,account.customerName,cart,total,"FIADO",paid,account.balance);val destination=phoneNumber.ifBlank { account.phoneNumber };cart=emptyList();received="";customerName="";phoneNumber="";notice="Fiado agregado a la cuenta. Deuda acumulada: ${cash(account.balance)}";if(destination.isNotBlank()) sendWhatsApp(destination,receipt) else notice="Fiado agregado. Ingresa WhatsApp para enviar la boleta"
                                }
                            },enabled=cart.isNotEmpty(),modifier=Modifier.weight(1f)) { Text("Dejar fiado") }
                        }
                        TextButton(onClick={cart=emptyList();received=""}) { Text("Vaciar compra") }
                    }
                    3 -> { SectionBanner("VENTAS", "Revisa tus operaciones guardadas", androidx.compose.ui.graphics.Color(0xFFFF6B6B), "↗"); Text("Historial de ventas",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold); LazyColumn { items(sales) { s -> ElevatedCard(Modifier.fillMaxWidth().padding(vertical=4.dp)) { Column(Modifier.padding(12.dp)) { Text(s.date);Text("Cliente: ${s.customerName}",fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary);Text(cash(s.total),fontWeight=FontWeight.Bold);s.lines.forEach { Text("${it.name}: ${num(it.qty)} × ${cash(it.price)}") } } } } } }
                    4 -> {
                        SectionBanner("FIADOS Y CUENTAS POR COBRAR","Controla deudas y abonos de tus clientes",androidx.compose.ui.graphics.Color(0xFFFFB74D),"S/")
                        Text("CLIENTES Y PERMISOS PARA FIAR",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                        OutlinedTextField(customerFormName,{customerFormName=it},label={Text("Nombre del cliente")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        OutlinedTextField(customerFormPhone,{customerFormPhone=it.filter { ch -> ch.isDigit() || ch=='+' }.take(16)},label={Text("WhatsApp (opcional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),modifier=Modifier.fillMaxWidth(),singleLine=true)
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked=customerCanCredit,onCheckedChange={customerCanCredit=it})
                            Text(if(customerCanCredit) "Puede fiar" else "No puede fiar",fontWeight=FontWeight.Bold,color=if(customerCanCredit) androidx.compose.ui.graphics.Color(0xFF34D399) else MaterialTheme.colorScheme.error)
                        }
                        Button(onClick={
                            val cleanName=customerFormName.trim()
                            if(cleanName.isBlank()) notice="Escribe el nombre del cliente"
                            else {
                                val digits=customerFormPhone.filter(Char::isDigit)
                                val existing=customers.firstOrNull { c -> (digits.isNotBlank() && c.phone.filter(Char::isDigit)==digits) || c.name.trim().equals(cleanName,ignoreCase=true) }
                                val updated=if(existing!=null) customers.map { if(it.id==existing.id) it.copy(name=cleanName,phone=customerFormPhone,canCredit=customerCanCredit) else it } else listOf(Customer(System.currentTimeMillis(),cleanName,customerFormPhone,customerCanCredit))+customers
                                storeCustomers(updated)
                                notice=if(customerCanCredit) "Cliente guardado: puede fiar" else "Cliente guardado: no puede fiar"
                                customerFormName="";customerFormPhone="";customerCanCredit=true
                            }
                        },modifier=Modifier.fillMaxWidth()) { Text("Guardar cliente y permiso") }
                        OutlinedTextField(customerSearch,{customerSearch=it},label={Text("Buscar cliente")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        LazyColumn(Modifier.heightIn(max=230.dp)) {
                            items(customers.filter { it.name.contains(customerSearch,true) || it.phone.contains(customerSearch,true) },key={it.id}) { c ->
                                ListItem(headlineContent={Text(c.name,fontWeight=FontWeight.Bold)},supportingContent={Text(if(c.phone.isBlank()) "Sin WhatsApp" else c.phone)},trailingContent={
                                    Column(horizontalAlignment=androidx.compose.ui.Alignment.End) {
                                        Text(if(c.canCredit) "PUEDE FIAR" else "NO PUEDE FIAR",color=if(c.canCredit) androidx.compose.ui.graphics.Color(0xFF34D399) else MaterialTheme.colorScheme.error,fontWeight=FontWeight.Bold)
                                        TextButton(onClick={storeCustomers(customers.map { if(it.id==c.id) it.copy(canCredit=!it.canCredit) else it });notice=if(c.canCredit) "Permiso retirado a ${c.name}" else "Permiso concedido a ${c.name}"}) { Text(if(c.canCredit) "Bloquear" else "Autorizar") }
                                    }
                                })
                                HorizontalDivider()
                            }
                            if(customers.isEmpty()) item { Text("Aún no registras clientes. Agrega aquí a las personas autorizadas.") }
                        }
                        HorizontalDivider()
                        Text("Saldo pendiente: ${cash(credits.sumOf { it.balance })}",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
                        Text("Clientes con deuda: ${credits.count { it.balance > 0.009 }}")
                        Text("Cada compra fiada conserva su precio del día. Si cambias el precio de un artículo, solo se aplicará a los nuevos fiados; las compras anteriores no se modifican.",style=MaterialTheme.typography.bodySmall,color=androidx.compose.ui.graphics.Color(0xFFCBD0D5))
                        LazyColumn(Modifier.weight(1f)) {
                            items(credits,key={it.id}) { c ->
                                ElevatedCard(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
                                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                        Text(c.customerName,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                                        Text(if(c.balance > 0.009) "PENDIENTE" else "CANCELADO",fontWeight=FontWeight.Bold,color=if(c.balance > 0.009) androidx.compose.ui.graphics.Color(0xFFFFB74D) else androidx.compose.ui.graphics.Color(0xFF34D399))
                                        Text("Fecha: ${c.date} · Total: ${cash(c.total)}")
                                        if(c.phoneNumber.isNotBlank()) Text("WhatsApp: ${c.phoneNumber}")
                                        Text("Abonado: ${cash(c.paid)}",color=androidx.compose.ui.graphics.Color(0xFF34D399))
                                        Text("Debe: ${cash(c.balance)}",fontWeight=FontWeight.Black,color=androidx.compose.ui.graphics.Color(0xFFFFB74D))
                                        c.lines.forEach { Text("${it.name}: ${num(it.qty)} × ${cash(it.price)}") }
                                        c.payments.forEachIndexed { index,p -> Text("Abono ${index+1}: ${p.date} — ${cash(p.amount)}",style=MaterialTheme.typography.bodySmall) }
                                        if(c.balance > 0.009) Button(onClick={paymentAccount=c;paymentAmount=""},modifier=Modifier.fillMaxWidth()) { Text("Registrar abono") }
                                    }
                                }
                            }
                            if(credits.isEmpty()) item { Text("Todavía no hay deudores registrados.") }
                        }
                        if(paymentAccount!=null) {
                            AlertDialog(
                                onDismissRequest={paymentAccount=null},
                                title={Text("Registrar abono — ${paymentAccount!!.customerName}")},
                                text={Column {
                                    Text("Saldo pendiente: ${cash(paymentAccount!!.balance)}")
                                    OutlinedTextField(paymentAmount,{paymentAmount=it},label={Text("Monto del abono (S/)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
                                }},
                                confirmButton={TextButton(onClick={
                                    val amount=paymentAmount.replace(",",".").toDoubleOrNull()
                                    val current=paymentAccount
                                    if(amount==null || amount<=0) notice="Ingresa un abono válido"
                                    else if(current!=null && amount>current.balance+0.001) notice="El abono supera la deuda pendiente"
                                    else if(current!=null) {
                                        val date=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date())
                                        storeCredits(credits.map { if(it.id==current.id) it.copy(paid=it.paid+amount,balance=(it.balance-amount).coerceAtLeast(0.0),payments=it.payments+CreditPayment(date,amount)) else it })
                                        notice="Abono registrado correctamente";paymentAccount=null
                                    }
                                }) { Text("Guardar abono") }},
                                dismissButton={TextButton(onClick={paymentAccount=null}) { Text("Cancelar") }}
                            )
                        }
                    }
                    5 -> {
                        SectionBanner("RESPALDO", "Protege los datos de tu tienda", androidx.compose.ui.graphics.Color(0xFF34D399), "✓")
                        Text("Respaldo automático en este teléfono",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Text("La aplicación guarda automáticamente una sola copia de seguridad con tus artículos, ventas y cuentas de fiado. Cada actualización reemplaza el archivo anterior para no llenar la memoria.")
                        val backupFile=java.io.File(ctx.filesDir,"tienda_san_luis_backup.json")
                        Text(if(backupFile.exists()) "Último respaldo: ${SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()).format(Date(prefs.getLong("backup_last_saved",backupFile.lastModified())))}" else "Respaldo automático aún no creado")
                        Button(onClick={tapSound();writeAutomaticBackup();notice="Respaldo local actualizado correctamente."},modifier=Modifier.fillMaxWidth()) { Text("Actualizar respaldo ahora") }
                        HorizontalDivider()
                        Text("Respaldo manual",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                        Text("Puedes exportar una copia adicional o importar un archivo para recuperar los datos en otro teléfono.")
                        OutlinedButton(onClick={tapSound();export.launch("TiendaSanLuis_respaldo.json")},modifier=Modifier.fillMaxWidth()) { Text("Exportar respaldo") }
                        OutlinedButton(onClick={tapSound();import.launch(arrayOf("application/json","text/*"))},modifier=Modifier.fillMaxWidth()) { Text("Importar respaldo") }
                        Text("El respaldo automático conserva una sola copia local. Para recuperar los datos en otro teléfono, exporta el archivo e impórtalo allí.",style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(notice.isNotBlank()) Text(notice,color=MaterialTheme.colorScheme.primary)
            }
        }
    }
}
