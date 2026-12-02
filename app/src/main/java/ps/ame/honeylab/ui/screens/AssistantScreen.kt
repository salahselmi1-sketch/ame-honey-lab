package ps.ame.honeylab.ui.screens

import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.ai.AssistantReply
import ps.ame.honeylab.core.ai.HoneyAssistant
import ps.ame.honeylab.core.ai.HoneyKnowledge
import ps.ame.honeylab.core.ai.ReplyKind
import ps.ame.honeylab.core.ai.SampleFacts
import ps.ame.honeylab.data.SampleEntity
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.resOf
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Num
import java.util.Locale

private data class ChatMsg(val fromUser: Boolean, val text: String, val reply: AssistantReply? = null)

/**
 * "Ask the honey lab": offline bilingual assistant. Sample answers come only from approved measurements and the
 * inference engine; general answers come from the curated knowledge base with their sources.
 */
@Composable
fun AssistantScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lang = AppLanguage.current()
    val assistant = remember { HoneyAssistant(HoneyKnowledge.entries) }
    val messages = remember { mutableStateListOf(ChatMsg(false, ctx.getString(R.string.assistant_welcome))) }
    var input by remember { mutableStateOf("") }
    var sample by remember { mutableStateOf<SampleEntity?>(null) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { st -> if (st == TextToSpeech.SUCCESS) { engine?.language = Locale(lang); tts = engine } }
        onDispose { engine?.shutdown() }
    }

    fun ask(q: String) {
        if (q.isBlank()) return
        messages += ChatMsg(true, q)
        input = ""
        scope.launch {
            val reply = withContext(Dispatchers.Default) {
                val facts = sample?.let { s ->
                    repo.evaluate(s.id)?.let { e ->
                        SampleFacts(s.sampleCode, e.measurements, e.inference, e.quality,
                            { p -> resOf(ctx, "param_" + p.key, p.key) }, { t -> resOf(ctx, "test_" + t.name.lowercase(), t.name) })
                    }
                }
                assistant.answer(q, lang, facts)
            }
            messages += ChatMsg(false, reply.text, reply)
        }
    }

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { ask(it) }
    }

    LabScaffold(stringResource(R.string.sec_assistant), onBack) {
        Note(stringResource(R.string.assistant_intro))
        SamplePicker(sample?.id) { sample = it }
        ChipsRow {
            val suggestions = if (sample != null) listOf(R.string.q_summary, R.string.q_moisture, R.string.q_next, R.string.q_adulteration, R.string.q_why)
            else listOf(R.string.q_crystallize, R.string.q_hmf, R.string.q_store, R.string.q_calibrate, R.string.q_adulteration_general)
            for (id in suggestions) AssistChip(onClick = { ask(ctx.getString(id)) }, label = { Text(stringResource(id)) })
        }
        for (m in messages) {
            Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                Column(
                    Modifier.widthIn(max = 340.dp)
                        .background(if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                        .padding(10.dp)
                ) {
                    Text(m.text, style = MaterialTheme.typography.bodyMedium)
                    m.reply?.let { r ->
                        val kind = when (r.kind) {
                            ReplyKind.SAMPLE_DATA -> stringResource(R.string.answer_from_sample)
                            ReplyKind.KNOWLEDGE -> stringResource(R.string.answer_from_kb, Num.fmt(r.confidence * 100, 0))
                            ReplyKind.FALLBACK -> stringResource(R.string.answer_unknown)
                        }
                        Text(kind + if (r.sources.isNotEmpty()) " · " + r.sources.take(3).joinToString() else "", style = MaterialTheme.typography.labelSmall, color = HoneyGold)
                        if (tts != null) IconButton(onClick = { tts?.speak(r.text, TextToSpeech.QUEUE_FLUSH, null, "a") }) { Icon(Icons.Filled.VolumeUp, stringResource(R.string.read_aloud)) }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.ask_placeholder)) })
            IconButton(onClick = {
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == AppLanguage.AR) "ar" else "en-US")
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                runCatching { speech.launch(i) }
            }) { Icon(Icons.Filled.Mic, stringResource(R.string.voice_question)) }
            IconButton(onClick = { ask(input) }) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send)) }
        }
    }
}
