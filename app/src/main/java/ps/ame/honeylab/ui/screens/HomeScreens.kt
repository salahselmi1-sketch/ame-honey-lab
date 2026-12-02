package ps.ame.honeylab.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.ui.Routes
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.theme.HoneyAmber
import ps.ame.honeylab.ui.theme.HoneyDark
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.AppLanguage

/** First-launch language choice; the device language is pre-selected. */
@Composable
fun LanguagePickerScreen(onDone: () -> Unit) {
    val prefs = LocalPrefs.current
    var choice by remember { mutableStateOf(AppLanguage.deviceDefault()) }
    Column(
        Modifier.fillMaxSize().background(HoneyDark).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.EmojiNature, null, tint = HoneyGold, modifier = Modifier.size(96.dp))
        Spacer(Modifier.height(12.dp))
        Text("AME Honey Lab", color = HoneyGold, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("مختبر العسل الذكي", color = HoneyGold, fontSize = 22.sp)
        Spacer(Modifier.height(32.dp))
        // Shown in both languages because the user has not chosen yet
        Text("اختر لغة التطبيق  •  Choose app language", color = androidx.compose.ui.graphics.Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        for ((tag, label) in listOf(AppLanguage.AR to "العربية", AppLanguage.EN to "English")) {
            val sel = choice == tag
            OutlinedButton(
                onClick = { choice = tag }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                border = BorderStroke(if (sel) 3.dp else 1.dp, HoneyGold),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if (sel) HoneyAmber else HoneyDark, contentColor = androidx.compose.ui.graphics.Color.White),
            ) { Text(label + if (tag == AppLanguage.deviceDefault()) "  ✓ (device / الجهاز)" else "", fontSize = 18.sp) }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = {
            prefs.firstRunDone = true
            val changes = choice != AppLanguage.current()
            AppLanguage.apply(choice)
            if (!changes) onDone() // otherwise the activity is re-created in the new language and starts at Home
        }, colors = ButtonDefaults.buttonColors(containerColor = HoneyGold, contentColor = HoneyDark), modifier = Modifier.fillMaxWidth()) {
            Text(if (choice == AppLanguage.AR) "متابعة" else "Continue", fontSize = 18.sp)
        }
    }
}

data class Section(val route: String, val title: Int, val icon: ImageVector)

val sections = listOf(
    Section(Routes.ASSISTANT, R.string.sec_assistant, Icons.Filled.AutoAwesome),
    Section(Routes.INSPECTION, R.string.sec_inspection, Icons.Filled.FactCheck),
    Section(Routes.CAMERA, R.string.sec_camera, Icons.Filled.CameraAlt),
    Section(Routes.COLOR, R.string.sec_color, Icons.Filled.Palette),
    Section(Routes.VISCOSITY, R.string.sec_viscosity, Icons.Filled.WaterDrop),
    Section(Routes.DENSITY, R.string.sec_density, Icons.Filled.LineWeight),
    Section(Routes.TRANSPARENCY, R.string.sec_transparency, Icons.Filled.Opacity),
    Section(Routes.CRYSTAL, R.string.sec_crystal, Icons.Filled.AcUnit),
    Section(Routes.IMPURITY, R.string.sec_impurity, Icons.Filled.FilterAlt),
    Section(Routes.SPECTRAL, R.string.sec_spectral, Icons.Filled.Gradient),
    Section(Routes.MICROSCOPY, R.string.sec_microscopy, Icons.Filled.Biotech),
    Section(Routes.CHEMISTRY, R.string.sec_chemistry, Icons.Filled.Science),
    Section(Routes.ADULTERATION, R.string.sec_adulteration, Icons.Filled.ReportProblem),
    Section(Routes.ENGINE, R.string.sec_engine, Icons.Filled.Psychology),
    Section(Routes.HONEY_DB, R.string.sec_honeydb, Icons.Filled.MenuBook),
    Section(Routes.SAMPLES, R.string.sec_samples, Icons.Filled.Inventory2),
    Section(Routes.COMPARE, R.string.sec_compare, Icons.Filled.CompareArrows),
    Section(Routes.TRAINING, R.string.sec_training, Icons.Filled.ModelTraining),
    Section(Routes.CALIBRATION, R.string.sec_calibration, Icons.Filled.Tune),
    Section(Routes.TOOLS, R.string.sec_tools, Icons.Filled.Build),
    Section(Routes.REPORTS, R.string.sec_reports, Icons.Filled.PictureAsPdf),
    Section(Routes.STANDARDS, R.string.sec_standards, Icons.Filled.Gavel),
    Section(Routes.SENSORS, R.string.sec_sensors, Icons.Filled.Sensors),
    Section(Routes.SETTINGS, R.string.sec_settings, Icons.Filled.Settings),
)

@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val cals by repo.dao.calibrations().collectAsState(initial = emptyList())
    val open by repo.dao.openSessions().collectAsState(initial = emptyList())
    val now = System.currentTimeMillis()
    val expired = cals.count { it.active && it.validUntilMs < now }
    LabScaffold(stringResource(R.string.app_name), onBack = null, scroll = false, actions = {
        IconButton(onClick = { onOpen(Routes.SETTINGS) }) { Icon(Icons.Filled.Settings, stringResource(R.string.sec_settings)) }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(150.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(prefs.apiaryName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodySmall)
                    if (expired > 0) Text(stringResource(R.string.recalibration_needed, expired), color = WarnOrange, modifier = Modifier.clickable { onOpen(Routes.CALIBRATION) }.padding(top = 6.dp))
                    if (open.isNotEmpty()) Text(stringResource(R.string.open_sessions, open.size), color = HoneyAmber, modifier = Modifier.clickable { onOpen(Routes.INSPECTION) }.padding(top = 6.dp))
                }
            }
            items(sections) { s ->
                Card(
                    Modifier.fillMaxWidth().height(110.dp).clickable { onOpen(s.route) }, shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(s.icon, null, tint = HoneyAmber, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(s.title), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
