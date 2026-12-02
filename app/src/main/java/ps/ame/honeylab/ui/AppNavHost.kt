package ps.ame.honeylab.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ps.ame.honeylab.ui.screens.AdulterationScreen
import ps.ame.honeylab.ui.screens.AssistantScreen
import ps.ame.honeylab.ui.screens.CalibrationScreen
import ps.ame.honeylab.ui.screens.ChemistryScreen
import ps.ame.honeylab.ui.screens.ColorLabScreen
import ps.ame.honeylab.ui.screens.CompareScreen
import ps.ame.honeylab.ui.screens.CrystalLabScreen
import ps.ame.honeylab.ui.screens.DensityMoistureScreen
import ps.ame.honeylab.ui.screens.EngineScreen
import ps.ame.honeylab.ui.screens.HomeScreen
import ps.ame.honeylab.ui.screens.HoneyDbScreen
import ps.ame.honeylab.ui.screens.HoneyTypeScreen
import ps.ame.honeylab.ui.screens.ImpurityLabScreen
import ps.ame.honeylab.ui.screens.InspectionScreen
import ps.ame.honeylab.ui.screens.LanguagePickerScreen
import ps.ame.honeylab.ui.screens.MicroscopyScreen
import ps.ame.honeylab.ui.screens.ReportsScreen
import ps.ame.honeylab.ui.screens.SampleDetailScreen
import ps.ame.honeylab.ui.screens.SampleEditScreen
import ps.ame.honeylab.ui.screens.SamplesScreen
import ps.ame.honeylab.ui.screens.SensorsScreen
import ps.ame.honeylab.ui.screens.SettingsScreen
import ps.ame.honeylab.ui.screens.SmartCameraScreen
import ps.ame.honeylab.ui.screens.SpectralScreen
import ps.ame.honeylab.ui.screens.StandardsScreen
import ps.ame.honeylab.ui.screens.ToolsGuideScreen
import ps.ame.honeylab.ui.screens.TrainingScreen
import ps.ame.honeylab.ui.screens.TransparencyLabScreen
import ps.ame.honeylab.ui.screens.ViscosityScreen

object Routes {
    const val LANGUAGE = "language"
    const val HOME = "home"
    const val INSPECTION = "inspection"
    const val CAMERA = "camera"
    const val COLOR = "color"
    const val VISCOSITY = "viscosity"
    const val DENSITY = "density"
    const val TRANSPARENCY = "transparency"
    const val CRYSTAL = "crystal"
    const val IMPURITY = "impurity"
    const val SPECTRAL = "spectral"
    const val MICROSCOPY = "microscopy"
    const val CHEMISTRY = "chemistry"
    const val ADULTERATION = "adulteration"
    const val ENGINE = "engine"
    const val HONEY_DB = "honeydb"
    const val HONEY_TYPE = "honeytype"
    const val SAMPLES = "samples"
    const val SAMPLE = "sample"
    const val SAMPLE_EDIT = "sample_edit"
    const val COMPARE = "compare"
    const val TRAINING = "training"
    const val CALIBRATION = "calibration"
    const val TOOLS = "tools"
    const val REPORTS = "reports"
    const val STANDARDS = "standards"
    const val SETTINGS = "settings"
    const val SENSORS = "sensors"
    const val ASSISTANT = "assistant"
}

@Composable
fun AppNavHost(startAtLanguagePicker: Boolean, onThemeChanged: (String) -> Unit) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(nav, startDestination = if (startAtLanguagePicker) Routes.LANGUAGE else Routes.HOME) {
        composable(Routes.LANGUAGE) {
            LanguagePickerScreen(onDone = {
                nav.navigate(Routes.HOME) { popUpTo(Routes.LANGUAGE) { inclusive = true } }
            })
        }
        composable(Routes.HOME) { HomeScreen(onOpen = { nav.navigate(it) }) }
        composable(Routes.INSPECTION) { InspectionScreen(back) }
        composable(Routes.CAMERA) { SmartCameraScreen(back) }
        composable(Routes.COLOR) { ColorLabScreen(back) }
        composable(Routes.VISCOSITY) { ViscosityScreen(back) }
        composable(Routes.DENSITY) { DensityMoistureScreen(back) }
        composable(Routes.TRANSPARENCY) { TransparencyLabScreen(back) }
        composable(Routes.CRYSTAL) { CrystalLabScreen(back) }
        composable(Routes.IMPURITY) { ImpurityLabScreen(back) }
        composable(Routes.SPECTRAL) { SpectralScreen(back) }
        composable(Routes.MICROSCOPY) { MicroscopyScreen(back) }
        composable(Routes.CHEMISTRY) { ChemistryScreen(back) }
        composable(Routes.ADULTERATION) { AdulterationScreen(back) }
        composable(Routes.ENGINE) { EngineScreen(back) }
        composable(Routes.HONEY_DB) { HoneyDbScreen(back, onOpen = { nav.navigate("${Routes.HONEY_TYPE}/$it") }) }
        composable("${Routes.HONEY_TYPE}/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
            HoneyTypeScreen(it.arguments?.getString("id") ?: "", back)
        }
        composable(Routes.SAMPLES) { SamplesScreen(back, onOpen = { id -> nav.navigate("${Routes.SAMPLE}/$id") }, onNew = { nav.navigate("${Routes.SAMPLE_EDIT}/0") }) }
        composable("${Routes.SAMPLE}/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
            val id = it.arguments?.getLong("id") ?: 0L
            SampleDetailScreen(id, back, onEdit = { nav.navigate("${Routes.SAMPLE_EDIT}/$id") }, onReport = { nav.navigate(Routes.REPORTS) })
        }
        composable("${Routes.SAMPLE_EDIT}/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
            SampleEditScreen(it.arguments?.getLong("id") ?: 0L, back)
        }
        composable(Routes.COMPARE) { CompareScreen(back) }
        composable(Routes.TRAINING) { TrainingScreen(back) }
        composable(Routes.CALIBRATION) { CalibrationScreen(back) }
        composable(Routes.TOOLS) { ToolsGuideScreen(back) }
        composable(Routes.REPORTS) { ReportsScreen(back) }
        composable(Routes.STANDARDS) { StandardsScreen(back) }
        composable(Routes.SETTINGS) { SettingsScreen(back, onThemeChanged) }
        composable(Routes.SENSORS) { SensorsScreen(back) }
        composable(Routes.ASSISTANT) { AssistantScreen(back) }
    }
}

