package ps.ame.honeylab.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance

/** Localised labels looked up by naming convention: param_<key>, prov_<NAME>, any <prefix><code>. */
@Composable
fun paramLabel(p: Parameter): String = res("param_" + p.key, p.key)

@Composable
fun provLabel(p: Provenance): String = res("prov_" + p.name.lowercase(), p.name)

@Composable
fun res(name: String, fallback: String): String {
    val ctx = LocalContext.current
    val id = ctx.resources.getIdentifier(name, "string", ctx.packageName)
    return if (id != 0) ctx.getString(id) else fallback
}

fun resOf(ctx: android.content.Context, name: String, fallback: String): String {
    val id = ctx.resources.getIdentifier(name, "string", ctx.packageName)
    return if (id != 0) ctx.getString(id) else fallback
}
