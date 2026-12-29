package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.VoiceController
import com.example.data.StudioResult
import com.example.data.StudioToolType
import com.example.ui.StudioPhase
import com.example.ui.StudioScreenState
import com.example.ui.components.copyTextToClipboard
import com.example.ui.components.sharePlainText
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun StudioToolDetailScreen(
    tool: StudioToolType,
    state: StudioScreenState,
    voiceController: VoiceController,
    speakingMessageId: String?,
    onBack: () -> Unit,
    onUpdateInput: (String) -> Unit,
    onSelectOption: (String) -> Unit,
    onRun: () -> Unit,
    onSelectQuizAnswer: (Int, Int) -> Unit,
    onNotify: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("studio_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Studio")
            }
            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = tool.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                OutlinedTextField(
                    value = state.inputText,
                    onValueChange = onUpdateInput,
                    label = { Text(tool.inputLabel) },
                    placeholder = { Text(tool.inputHint) },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_tool_input"),
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = tool.optionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tool.options) { opt ->
                            FilterChip(
                                selected = state.selectedOption == opt,
                                onClick = { onSelectOption(opt) },
                                label = { Text(opt) },
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onRun,
                    enabled = state.phase !is StudioPhase.Loading && state.inputText.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("studio_generate_button"),
                ) {
                    if (state.phase is StudioPhase.Loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Generating with Gemini…")
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.studio_generate))
                    }
                }
            }

            item {
                when (val phase = state.phase) {
                    StudioPhase.Idle, StudioPhase.Loading -> Unit
                    is StudioPhase.Error -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Text(phase.message, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }

                    is StudioPhase.Success -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "JSON • ${phase.modelUsed}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        RenderStudioResult(
                            result = phase.result,
                            quizSelections = state.quizSelections,
                            voiceController = voiceController,
                            speakingMessageId = speakingMessageId,
                            onSelectQuizAnswer = onSelectQuizAnswer,
                            onCopy = { label, text ->
                                copyTextToClipboard(context, label, text)
                                onNotify("$label copied.")
                            },
                            onShare = { text -> sharePlainText(context, text) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenderStudioResult(
    result: StudioResult,
    quizSelections: Map<Int, Int>,
    voiceController: VoiceController,
    speakingMessageId: String?,
    onSelectQuizAnswer: (Int, Int) -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
) {
    when (result) {
        is StudioResult.Translation -> {
            val d = result.data
            val speakId = "studio_translation_tts"
            SurfaceCard {
                Text(
                    text = "Detected: ${d.detectedLanguage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = d.translatedText,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (d.pronunciation.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = d.pronunciation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (d.keyPhrases.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    d.keyPhrases.forEach { phrase ->
                        Text(
                            text = "• $phrase",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                ResultActionBar(
                    isSpeaking = speakingMessageId == speakId,
                    onSpeak = { voiceController.toggleSpeak(speakId, d.translatedText) },
                    onCopy = { onCopy("Translation", d.translatedText) },
                    onShare = { onShare(d.translatedText) },
                )
            }
        }

        is StudioResult.Quiz -> {
            val d = result.data
            val score = d.questions.withIndex().count { (idx, q) -> quizSelections[idx] == q.correctIndex }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(d.topic, style = MaterialTheme.typography.titleLarge)
                            Text(d.difficulty, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "Score $score/${d.questions.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                d.questions.forEachIndexed { qIdx, q ->
                    val chosen = quizSelections[qIdx]
                    SurfaceCard {
                        Text(
                            text = "${qIdx + 1}. ${q.question}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            q.options.forEachIndexed { oIdx, opt ->
                                val isPicked = chosen == oIdx
                                val isCorrect = oIdx == q.correctIndex
                                val bg = when {
                                    chosen == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    isCorrect -> EmeraldSuccess.copy(alpha = 0.2f)
                                    isPicked -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                }
                                val borderColor = when {
                                    chosen == null -> MaterialTheme.colorScheme.outlineVariant
                                    isCorrect -> EmeraldSuccess
                                    isPicked -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = bg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = chosen == null) {
                                            onSelectQuizAnswer(qIdx, oIdx)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = opt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (chosen != null && isCorrect) {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Correct", tint = EmeraldSuccess)
                                        }
                                    }
                                }
                            }
                        }
                        if (chosen != null && q.explanation.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = q.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        is StudioResult.Code -> {
            val d = result.data
            SurfaceCard {
                Text(d.summary, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Column {
                        Text(
                            text = d.language.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = d.code,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                d.explanationPoints.forEach { pt ->
                    Text("• $pt", style = MaterialTheme.typography.bodySmall)
                }
                if (d.complexityNote.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = d.complexityNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                ResultActionBar(
                    isSpeaking = false,
                    showSpeak = false,
                    onSpeak = {},
                    onCopy = { onCopy("Code", d.code) },
                    onShare = { onShare(d.code) },
                )
            }
        }

        is StudioResult.Summary -> {
            val d = result.data
            val speakId = "studio_summary_tts"
            SurfaceCard {
                Text(d.headline, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(d.tldr, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Text("Key Points", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                d.keyPoints.forEach { pt -> Text("• $pt", style = MaterialTheme.typography.bodyMedium) }
                if (d.actionItems.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Action Items", style = MaterialTheme.typography.labelLarge, color = EmeraldSuccess)
                    d.actionItems.forEach { act -> Text("→ $act", style = MaterialTheme.typography.bodyMedium) }
                }
                val combined = "${d.headline}\n\n${d.tldr}\n\n" + d.keyPoints.joinToString("\n") { "• $it" }
                ResultActionBar(
                    isSpeaking = speakingMessageId == speakId,
                    onSpeak = { voiceController.toggleSpeak(speakId, combined) },
                    onCopy = { onCopy("Summary", combined) },
                    onShare = { onShare(combined) },
                )
            }
        }

        is StudioResult.ContentDraft -> {
            val d = result.data
            val speakId = "studio_draft_tts"
            val fullText = buildString {
                appendLine(d.headline)
                appendLine()
                appendLine(d.hook)
                appendLine()
                appendLine(d.body)
                if (d.hashtags.isNotEmpty()) {
                    appendLine()
                    append(d.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" })
                }
            }
            SurfaceCard {
                Text(d.headline, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = d.hook,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.height(8.dp))
                Text(d.body, style = MaterialTheme.typography.bodyLarge)
                if (d.hashtags.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        d.hashtags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = if (tag.startsWith("#")) tag else "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                ResultActionBar(
                    isSpeaking = speakingMessageId == speakId,
                    onSpeak = { voiceController.toggleSpeak(speakId, fullText) },
                    onCopy = { onCopy("Post draft", fullText) },
                    onShare = { onShare(fullText) },
                )
            }
        }

        is StudioResult.Plan -> {
            val d = result.data
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SurfaceCard {
                    Text(d.goalTitle, style = MaterialTheme.typography.titleLarge)
                    Text(d.timeframe, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.height(6.dp))
                    Text(d.overview, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                d.steps.forEach { step ->
                    SurfaceCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = step.dayOrPhase,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Text(step.focus, style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(8.dp))
                        step.tasks.forEach { task ->
                            Text("• $task", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SurfaceCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun ResultActionBar(
    isSpeaking: Boolean,
    showSpeak: Boolean = true,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        if (showSpeak) {
            IconButton(onClick = onSpeak) {
                Icon(
                    imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.read_aloud),
                    tint = if (isSpeaking) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.copy_text))
        }
        IconButton(onClick = onShare) {
            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_text))
        }
    }
}
