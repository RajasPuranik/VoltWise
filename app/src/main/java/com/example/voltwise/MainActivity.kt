package com.example.voltwise

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.example.voltwise.theme.VoltWiseTheme
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// --- Data Models ---
enum class AppType { STAR, AC_COMPLEX, COMPLEX_FAN, SLIDER }

data class Appliance(
    val id: String,
    val name: String,
    val subtitle: String,
    val icon: ImageVector,
    val type: AppType,
    val canAlwaysOn: Boolean = false,
    
    // State
    var qty: Int = 0,
    var alwaysOn: Boolean = false,
    var hours: Float = 0.0f,
    
    // Specifics
    val starWattages: Map<Int, Int>? = null,
    var star: Int = 3,
    
    // AC
    val tonOptions: List<Pair<String, Float>>? = null,
    var tonMultiplier: Float = 1.0f,
    var temperature: Int = 24,
    
    // Fan
    var fanMode: String = "unknown",
    var bldcCount: Int = 0,
    
    // Slider
    val sliderMin: Int = 0,
    val sliderMax: Int = 0,
    var wattage: Int = 0
)

data class Tier(val limit: Int, val rate: Float)

val TARIFF_DICTIONARY = mapOf(
    "Mumbai" to listOf(Tier(100, 5.00f), Tier(300, 7.00f), Tier(500, 10.00f), Tier(Int.MAX_VALUE, 13.00f)),
    "Delhi" to listOf(Tier(200, 3.00f), Tier(400, 4.50f), Tier(800, 6.50f), Tier(Int.MAX_VALUE, 8.00f)),
    "Bengaluru" to listOf(Tier(100, 5.90f), Tier(200, 7.00f), Tier(Int.MAX_VALUE, 9.00f)),
    "Bangalore" to listOf(Tier(100, 5.90f), Tier(200, 7.00f), Tier(Int.MAX_VALUE, 9.00f)),
    "Chennai" to listOf(Tier(100, 4.50f), Tier(200, 6.00f), Tier(500, 8.00f), Tier(Int.MAX_VALUE, 11.00f)),
    "Hyderabad" to listOf(Tier(100, 1.45f), Tier(200, 2.60f), Tier(Int.MAX_VALUE, 6.50f)),
    "DEFAULT" to listOf(Tier(100, 3.00f), Tier(200, 4.50f), Tier(400, 6.50f), Tier(Int.MAX_VALUE, 8.00f))
)

// --- MainActivity ---
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        setContent {
            VoltWiseTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0F172A) // Dark background
                ) {
                    VoltWiseApp(fusedLocationClient, this)
                }
            }
        }
    }
}

@Composable
fun VoltWiseApp(fusedLocationClient: com.google.android.gms.location.FusedLocationProviderClient?, context: Context) {
    val coroutineScope = rememberCoroutineScope()
    var city by remember { mutableStateOf("Unknown") }
    var locationStatus by remember { mutableStateOf("Detecting Location...") }
    var currentTariff by remember { mutableStateOf(TARIFF_DICTIONARY["DEFAULT"]!!) }
    
    // State list
    val appliances = remember {
        mutableStateListOf(
            Appliance("ac", "Air Conditioner", "Cooling", Icons.Default.AcUnit, AppType.AC_COMPLEX, false, hours = 8f, starWattages = mapOf(5 to 1100, 4 to 1300, 3 to 1500, 2 to 1700, 1 to 1900), tonOptions = listOf("1.0 Ton" to 0.7f, "1.5 Ton" to 1.0f, "2.0 Ton" to 1.3f)),
            Appliance("fridge", "Refrigerator", "Avg Running Power", Icons.Default.Kitchen, AppType.STAR, true, hours = 24f, alwaysOn = true, starWattages = mapOf(5 to 15, 4 to 18, 3 to 22, 2 to 28, 1 to 35), star = 4),
            Appliance("fan", "Ceiling Fan", "Room Cooling", Icons.Default.Cyclone, AppType.COMPLEX_FAN, true, hours = 12f),
            Appliance("geyser", "Water Heater", "Geyser", Icons.Default.HotTub, AppType.SLIDER, false, hours = 0.5f, sliderMin = 1000, sliderMax = 3000, wattage = 2000),
            Appliance("tv", "Television", "Entertainment", Icons.Default.Tv, AppType.SLIDER, true, hours = 4f, sliderMin = 50, sliderMax = 300, wattage = 100),
            Appliance("washing", "Washing Machine", "Laundry", Icons.Default.LocalLaundryService, AppType.SLIDER, false, hours = 0.5f, sliderMin = 200, sliderMax = 1000, wattage = 500),
            Appliance("iron", "Iron", "Clothes", Icons.Default.Iron, AppType.SLIDER, false, hours = 0.25f, sliderMin = 500, sliderMax = 2000, wattage = 1000),
            Appliance("microwave", "Microwave", "Heating/Baking", Icons.Default.Microwave, AppType.STAR, false, hours = 0.25f, starWattages = mapOf(5 to 800, 4 to 900, 3 to 1000, 2 to 1100, 1 to 1200)),
            Appliance("led", "LED Bulbs", "Lighting", Icons.Default.Lightbulb, AppType.SLIDER, true, hours = 6f, sliderMin = 5, sliderMax = 40, wattage = 10)
        )
    }

    var requestPermission = remember { false }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            fetchLocation(fusedLocationClient, { c -> 
                city = c
                currentTariff = TARIFF_DICTIONARY[c] ?: TARIFF_DICTIONARY["DEFAULT"]!!
                locationStatus = "$c | ${if(TARIFF_DICTIONARY[c] != null) "Local" else "National Avg"} Tariff"
            }, {
                locationStatus = "Location Unavailable | National Avg"
            })
        } else {
            locationStatus = "Location Denied | National Avg"
        }
    }

    LaunchedEffect(Unit) {
        requestPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    // Calculations
    var dailyKwh by remember { mutableFloatStateOf(0f) }
    var monthlyKwh by remember { mutableFloatStateOf(0f) }
    var yearlyKwh by remember { mutableFloatStateOf(0f) }
    var monthlyCost by remember { mutableFloatStateOf(0f) }
    var insightText by remember { mutableStateOf("Add appliances to get tips.") }

    fun updateCalculations() {
        var dKwh = 0f
        var acKwh = 0f
        var fridgeStars = 5
        var hasFridge = false
        var hasNormalFan = false

        appliances.forEach { app ->
            if (app.qty > 0) {
                var watts = app.wattage.toFloat()
                if (app.type == AppType.STAR) {
                    watts = app.starWattages?.get(app.star)?.toFloat() ?: 0f
                } else if (app.type == AppType.AC_COMPLEX) {
                    val baseWatts = app.starWattages?.get(app.star)?.toFloat() ?: 0f
                    val tempDiff = 24 - app.temperature
                    val tempMultiplier = 1.0f + (tempDiff * 0.06f)
                    watts = baseWatts * app.tonMultiplier * tempMultiplier
                } else if (app.type == AppType.COMPLEX_FAN) {
                    if (app.fanMode == "unknown") watts = 60f
                    else if (app.fanMode == "dc") { watts = 75f; hasNormalFan = true }
                    else if (app.fanMode == "bldc") watts = 30f
                    else if (app.fanMode == "both") {
                        val bldc = Math.min(app.bldcCount, app.qty)
                        val dc = app.qty - bldc
                        watts = ((bldc * 30f) + (dc * 75f)) / app.qty
                        if (dc > 0) hasNormalFan = true
                    }
                }

                val hrs = if (app.alwaysOn) 24f else app.hours
                val kwh = (app.qty * watts * hrs) / 1000f
                dKwh += kwh

                if (app.id == "ac") acKwh += kwh
                if (app.id == "fridge") { hasFridge = true; fridgeStars = app.star }
            }
        }

        dailyKwh = dKwh
        monthlyKwh = dKwh * 30
        yearlyKwh = dKwh * 365

        // Cost
        var cost = 0f
        var remaining = monthlyKwh
        var prevLimit = 0
        for (tier in currentTariff) {
            val range = tier.limit - prevLimit
            if (remaining > range) {
                cost += range * tier.rate
                remaining -= range
            } else {
                cost += remaining * tier.rate
                break
            }
            prevLimit = tier.limit
        }
        monthlyCost = cost

        // Insights
        if (dKwh == 0f) {
            insightText = "Add appliances to get personalized energy-saving tips."
        } else if (acKwh > dKwh * 0.3f && acKwh > 0f) {
            insightText = "Tip: Your AC is consuming a lot. Setting it to 24°C can save roughly 6% per degree."
        } else if (hasNormalFan) {
            insightText = "Tip: Switching to BLDC fans can reduce your fan electricity costs by over 50%."
        } else if (hasFridge && fridgeStars <= 3) {
            insightText = "Tip: Consider upgrading to a 4 or 5-star refrigerator for long-term continuous savings."
        } else {
            insightText = "Great job! Keep appliances turned off when not in use to save more."
        }
    }

    // Trigger calculation when any state changes
    LaunchedEffect(appliances.toList(), currentTariff) {
        updateCalculations()
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        // Dashboard Header
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("VoltWise", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8))
                Text("📍 $locationStatus", fontSize = 12.sp, color = Color(0xFF94A3B8), modifier = Modifier.padding(bottom = 8.dp))
                
                Row(verticalAlignment = Alignment.Top) {
                    Text("₹", fontSize = 24.sp, color = Color(0xFF38BDF8))
                    Text(String.format("%.0f", monthlyCost), fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                
                Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    StatItem("Daily", String.format("%.1f kWh", dailyKwh))
                    StatItem("Monthly", String.format("%.1f kWh", monthlyKwh))
                    StatItem("Yearly", String.format("%.1f kWh", yearlyKwh))
                }
            }
        }

        // Insights Box
        if (dailyKwh > 0f) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0x1A10B981))
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lightbulb, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.padding(end = 8.dp))
                    Text(insightText, fontSize = 14.sp, color = Color.White)
                }
            }
        }

        // Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(1), // Stacked for mobile
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            itemsIndexed(appliances) { index, app ->
                ApplianceCard(
                    app = app,
                    onUpdate = { updatedApp ->
                        appliances[index] = updatedApp
                        updateCalculations()
                    }
                )
            }
        }
    }
}

@Composable
fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label.uppercase(), fontSize = 10.sp, color = Color(0xFF94A3B8))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplianceCard(app: Appliance, onUpdate: (Appliance) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(48.dp).background(Color(0x1AFFFFFF), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(app.icon, contentDescription = null, tint = Color(0xFF38BDF8))
                }
                Column(modifier = Modifier.padding(horizontal = 12.dp).weight(1f)) {
                    Text(app.name, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(app.subtitle, fontSize = 12.sp, color = Color(0xFF94A3B8))
                }
                // Qty Controls
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.background(Color(0x33000000), RoundedCornerShape(8.dp))
                ) {
                    IconButton(onClick = { if (app.qty > 0) {
                        val newApp = app.copy(qty = app.qty - 1)
                        if(newApp.type == AppType.COMPLEX_FAN && newApp.bldcCount > newApp.qty) newApp.bldcCount = newApp.qty
                        onUpdate(newApp)
                    } }, modifier = Modifier.size(32.dp)) {
                        Text("-", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Text("${app.qty}", color = Color.White, modifier = Modifier.padding(horizontal = 8.dp))
                    IconButton(onClick = { onUpdate(app.copy(qty = app.qty + 1)) }, modifier = Modifier.size(32.dp)) {
                        Text("+", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (app.qty > 0) {
                Spacer(modifier = Modifier.height(16.dp))
                
                // Specific Controls
                when (app.type) {
                    AppType.STAR -> {
                        Text("Efficiency Rating", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        Row {
                            for (i in 1..5) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (i <= app.star) Color(0xFFF59E0B) else Color.Gray,
                                    modifier = Modifier.clickable { onUpdate(app.copy(star = i)) }.padding(4.dp)
                                )
                            }
                        }
                    }
                    AppType.AC_COMPLEX -> {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Capacity", fontSize = 12.sp, color = Color(0xFF94A3B8))
                            Text(app.tonOptions?.find { it.second == app.tonMultiplier }?.first ?: "1.5 Ton", fontSize = 12.sp, color = Color(0xFF38BDF8), modifier = Modifier.clickable {
                                // Rotate options
                                val opts = app.tonOptions!!
                                val idx = opts.indexOfFirst { it.second == app.tonMultiplier }
                                val next = opts[(idx + 1) % opts.size]
                                onUpdate(app.copy(tonMultiplier = next.second))
                            })
                        }
                        
                        Text("Efficiency Rating", fontSize = 12.sp, color = Color(0xFF94A3B8), modifier = Modifier.padding(top = 8.dp))
                        Row {
                            for (i in 1..5) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (i <= app.star) Color(0xFFF59E0B) else Color.Gray,
                                    modifier = Modifier.clickable { onUpdate(app.copy(star = i)) }.padding(4.dp)
                                )
                            }
                        }
                        
                        Row(modifier = Modifier.fillMaxWidth().padding(top=8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Temperature", fontSize = 12.sp, color = Color(0xFF94A3B8))
                            Text("${app.temperature}°C", fontSize = 12.sp, color = Color(0xFF38BDF8))
                        }
                        Slider(
                            value = app.temperature.toFloat(),
                            onValueChange = { onUpdate(app.copy(temperature = it.toInt())) },
                            valueRange = 18f..30f,
                            steps = 11,
                            colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF38BDF8))
                        )
                    }
                    AppType.COMPLEX_FAN -> {
                        Text("Fan Type", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = app.fanMode == "unknown", onClick = { onUpdate(app.copy(fanMode = "unknown")) }, colors = RadioButtonDefaults.colors(selectedColor=Color(0xFF38BDF8)))
                            Text("Don't Know", color = Color.White, fontSize = 14.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val isDC = app.fanMode == "dc" || app.fanMode == "both"
                            val isBLDC = app.fanMode == "bldc" || app.fanMode == "both"
                            
                            Checkbox(checked = isDC && app.fanMode != "unknown", onCheckedChange = { chk -> 
                                val newMode = if(chk && isBLDC) "both" else if(chk) "dc" else if(isBLDC) "bldc" else "unknown"
                                val newApp = app.copy(fanMode = newMode)
                                if(newMode == "both" && newApp.qty < 2) newApp.qty = 2
                                onUpdate(newApp)
                            }, colors = CheckboxDefaults.colors(checkedColor=Color(0xFF38BDF8)))
                            Text("DC", color = Color.White, fontSize = 14.sp)
                            
                            Spacer(Modifier.width(16.dp))
                            
                            Checkbox(checked = isBLDC && app.fanMode != "unknown", onCheckedChange = { chk -> 
                                val newMode = if(chk && isDC) "both" else if(chk) "bldc" else if(isDC) "dc" else "unknown"
                                val newApp = app.copy(fanMode = newMode)
                                if(newMode == "both" && newApp.qty < 2) newApp.qty = 2
                                onUpdate(newApp)
                            }, colors = CheckboxDefaults.colors(checkedColor=Color(0xFF38BDF8)))
                            Text("BLDC", color = Color.White, fontSize = 14.sp)
                        }
                        
                        if(app.fanMode == "both" && app.qty > 1) {
                            Row(modifier = Modifier.fillMaxWidth().padding(top=8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("How many are BLDC?", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                Text("${Math.min(app.bldcCount, app.qty)}", fontSize = 12.sp, color = Color(0xFF38BDF8))
                            }
                            Slider(
                                value = Math.min(app.bldcCount, app.qty).toFloat(),
                                onValueChange = { onUpdate(app.copy(bldcCount = it.toInt())) },
                                valueRange = 0f..app.qty.toFloat(),
                                steps = Math.max(0, app.qty - 1),
                                colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF38BDF8))
                            )
                        }
                    }
                    AppType.SLIDER -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Wattage", fontSize = 12.sp, color = Color(0xFF94A3B8))
                            Text("${app.wattage}W", fontSize = 12.sp, color = Color(0xFF38BDF8))
                        }
                        Slider(
                            value = app.wattage.toFloat(),
                            onValueChange = { onUpdate(app.copy(wattage = it.toInt())) },
                            valueRange = app.sliderMin.toFloat()..app.sliderMax.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF38BDF8))
                        )
                    }
                }
                
                // Always On Toggle
                if (app.canAlwaysOn) {
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Always On (24h)", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        Switch(
                            checked = app.alwaysOn,
                            onCheckedChange = { onUpdate(app.copy(alwaysOn = it)) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF38BDF8))
                        )
                    }
                }
                
                // Hours Slider
                if (!app.alwaysOn) {
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Time Used/Day", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        val h = app.hours
                        val txt = if(h >= 1) String.format("%.1fh", h) else "${(h*60).toInt()}m"
                        Text(txt, fontSize = 12.sp, color = Color(0xFF38BDF8))
                    }
                    Slider(
                        value = app.hours,
                        onValueChange = { onUpdate(app.copy(hours = it)) },
                        valueRange = 0f..24f,
                        steps = 95, // 0.25 steps
                        colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF38BDF8))
                    )
                }
            }
        }
    }
}

// Utils
fun fetchLocation(fusedLocationClient: com.google.android.gms.location.FusedLocationProviderClient?, onSuccess: (String) -> Unit, onError: () -> Unit) {
    if (fusedLocationClient == null) { onError(); return }
    try {
        fusedLocationClient.lastLocation.addOnSuccessListener { loc: Location? ->
            if (loc != null) {
                Thread {
                    try {
                        val url = URL("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=${loc.latitude}&longitude=${loc.longitude}&localityLanguage=en")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.requestMethod = "GET"
                        val result = conn.inputStream.bufferedReader().readText()
                        val json = JSONObject(result)
                        val city = json.optString("city", json.optString("locality", ""))
                        if (city.isNotEmpty()) {
                            onSuccess(city)
                        } else {
                            onError()
                        }
                    } catch (e: Exception) {
                        onError()
                    }
                }.start()
            } else {
                onError()
            }
        }.addOnFailureListener {
            onError()
        }
    } catch(e: SecurityException) {
        onError()
    }
}
