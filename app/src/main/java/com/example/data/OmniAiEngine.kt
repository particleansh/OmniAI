package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "OmniAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiStreamOutcome(
    val text: String,
    val modelUsed: String,
)

class OmniAiEngine {

    private val defaultFallback by lazy {
        createGeneralModel(
            modelId = GeminiModelOption.FLASH_LITE.modelId,
            level = ThinkingLevel.MINIMAL,
            systemInstructionText = AiPersona.GENERAL.systemInstruction,
        )
    }

    private fun createGeneralModel(
        modelId: String,
        level: ThinkingLevel,
        systemInstructionText: String?,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelId,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = systemInstructionText?.takeIf { it.isNotBlank() }?.let {
            content { text(it) }
        },
    )

    private fun createStructuredModel(
        modelId: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 4096,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelId,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
    )

    private fun isTransientFailure(error: Exception): Boolean {
        if (error is RequestTimeoutException || error is QuotaExceededException) {
            return true
        }
        if (error is ServerException) {
            val msg = error.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        primaryModelId: String,
        fallback: GenerativeModel,
        fallbackModelId: String,
        block: suspend (GenerativeModel, String) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, primaryModelId) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "$primaryModelId timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to $fallbackModelId", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e) || primaryModelId == fallbackModelId) {
                throw e
            }
            Log.w(TAG, "$primaryModelId transient failure; failing over to $fallbackModelId", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, fallbackModelId) }
    }

    suspend fun streamChatTurn(
        selectedModel: GeminiModelOption,
        systemInstruction: String,
        history: List<Content>,
        userPrompt: String,
        imageBitmap: Bitmap?,
        onDelta: (accumulated: String, activeModelId: String) -> Unit,
    ): AiStreamOutcome {
        val primary = createGeneralModel(
            modelId = selectedModel.modelId,
            level = selectedModel.defaultThinking,
            systemInstructionText = systemInstruction,
        )
        val fallback = if (selectedModel == GeminiModelOption.FLASH_LITE) {
            defaultFallback
        } else {
            createGeneralModel(
                modelId = GeminiModelOption.FLASH_LITE.modelId,
                level = ThinkingLevel.MINIMAL,
                systemInstructionText = systemInstruction,
            )
        }
        val outgoingContent = content("user") {
            if (imageBitmap != null) {
                image(imageBitmap)
            }
            text(userPrompt)
        }

        return runWithFallback(
            primary = primary,
            primaryModelId = selectedModel.modelId,
            fallback = fallback,
            fallbackModelId = GeminiModelOption.FLASH_LITE.modelId,
        ) { model, activeModelId ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onDelta(buffer.toString(), activeModelId)
                }
            }
            AiStreamOutcome(text = buffer.toString(), modelUsed = activeModelId)
        }
    }

    suspend fun streamVisionAnalysis(
        selectedModel: GeminiModelOption,
        bitmap: Bitmap,
        prompt: String,
        onDelta: (accumulated: String, activeModelId: String) -> Unit,
    ): AiStreamOutcome {
        val instruction = AiPersona.GENERAL.systemInstruction
        val primary = createGeneralModel(
            modelId = selectedModel.modelId,
            level = selectedModel.defaultThinking,
            systemInstructionText = instruction,
        )
        val fallback = createGeneralModel(
            modelId = GeminiModelOption.FLASH_LITE.modelId,
            level = ThinkingLevel.MINIMAL,
            systemInstructionText = instruction,
        )
        val multimodalPrompt = content {
            image(bitmap)
            text(prompt)
        }

        return runWithFallback(
            primary = primary,
            primaryModelId = selectedModel.modelId,
            fallback = fallback,
            fallbackModelId = GeminiModelOption.FLASH_LITE.modelId,
        ) { model, activeModelId ->
            val buffer = StringBuilder()
            model.generateContentStream(multimodalPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onDelta(buffer.toString(), activeModelId)
                }
            }
            AiStreamOutcome(text = buffer.toString(), modelUsed = activeModelId)
        }
    }

    suspend fun runStudioTool(
        tool: StudioToolType,
        input: String,
        option: String,
        selectedModel: GeminiModelOption,
    ): Pair<StudioResult, String> {
        val schema = schemaForTool(tool)
        val prompt = buildPromptForTool(tool, input, option)
        val primary = createStructuredModel(
            modelId = selectedModel.modelId,
            level = selectedModel.defaultThinking,
            schema = schema,
            maxTokens = if (tool == StudioToolType.QUIZ_MAKER || tool == StudioToolType.SMART_PLANNER) 6144 else 4096,
        )
        val fallback = createStructuredModel(
            modelId = GeminiModelOption.FLASH_LITE.modelId,
            level = ThinkingLevel.MINIMAL,
            schema = schema,
            maxTokens = if (tool == StudioToolType.QUIZ_MAKER || tool == StudioToolType.SMART_PLANNER) 6144 else 4096,
        )

        val outcome = runWithFallback(
            primary = primary,
            primaryModelId = selectedModel.modelId,
            fallback = fallback,
            fallbackModelId = GeminiModelOption.FLASH_LITE.modelId,
        ) { model, activeModelId ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            AiStreamOutcome(text = buffer.toString(), modelUsed = activeModelId)
        }

        if (outcome.text.isBlank()) {
            throw IllegalStateException("Model returned an empty structured response.")
        }
        val json = JSONObject(outcome.text)
        val parsed = parseStudioResult(tool, json)
        return parsed to outcome.modelUsed
    }

    private fun schemaForTool(tool: StudioToolType): Schema = when (tool) {
        StudioToolType.TRANSLATOR -> Schema.obj(
            properties = mapOf(
                "detectedLanguage" to Schema.string(description = "Detected source language"),
                "translatedText" to Schema.string(description = "Natural accurate translation"),
                "pronunciation" to Schema.string(description = "Latin script pronunciation guide"),
                "keyPhrases" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 4 useful phrase breakdowns",
                ),
            ),
        )

        StudioToolType.QUIZ_MAKER -> Schema.obj(
            properties = mapOf(
                "topic" to Schema.string(description = "Quiz topic title"),
                "difficulty" to Schema.string(description = "Difficulty level"),
                "questions" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "question" to Schema.string(description = "Clear multiple-choice question"),
                            "options" to Schema.array(
                                items = Schema.string(),
                                description = "Exactly 4 answer choices",
                            ),
                            "correctIndex" to Schema.integer(description = "Zero-based index (0 to 3) of the right answer"),
                            "explanation" to Schema.string(description = "Brief explanation of why the answer is correct"),
                        ),
                    ),
                    description = "List of 4 multiple-choice questions",
                ),
            ),
        )

        StudioToolType.CODE_HELPER -> Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Concise overview of the solution or fix"),
                "language" to Schema.string(description = "Programming language name"),
                "code" to Schema.string(description = "Clean working source code"),
                "explanationPoints" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 5 concise explanation bullets",
                ),
                "complexityNote" to Schema.string(description = "Time and space complexity or performance tip"),
            ),
        )

        StudioToolType.SUMMARIZER -> Schema.obj(
            properties = mapOf(
                "headline" to Schema.string(description = "Short crisp headline"),
                "tldr" to Schema.string(description = "1 to 2 sentence summary"),
                "keyPoints" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 6 core takeaways",
                ),
                "actionItems" to Schema.array(
                    items = Schema.string(),
                    description = "Practical next steps or study actions",
                ),
            ),
        )

        StudioToolType.CONTENT_WRITER -> Schema.obj(
            properties = mapOf(
                "headline" to Schema.string(description = "Attention-grabbing title"),
                "hook" to Schema.string(description = "Strong opening hook"),
                "body" to Schema.string(description = "Full ready-to-publish copy or script"),
                "hashtags" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 6 relevant hashtags without spaces",
                ),
            ),
        )

        StudioToolType.SMART_PLANNER -> Schema.obj(
            properties = mapOf(
                "goalTitle" to Schema.string(description = "Clean goal title"),
                "timeframe" to Schema.string(description = "Timeframe label"),
                "overview" to Schema.string(description = "Short motivational strategy overview"),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "dayOrPhase" to Schema.string(description = "e.g., Day 1 or Phase 1"),
                            "focus" to Schema.string(description = "Primary focus theme"),
                            "tasks" to Schema.array(
                                items = Schema.string(),
                                description = "2 to 4 concrete tasks",
                            ),
                        ),
                    ),
                    description = "Structured sequence of 4 to 6 milestones",
                ),
            ),
        )
    }

    private fun buildPromptForTool(tool: StudioToolType, input: String, option: String): String =
        when (tool) {
            StudioToolType.TRANSLATOR ->
                "Translate the following text accurately and naturally into $option. Include pronunciation in Latin script and 2-4 helpful phrase notes.\n\nText:\n$input"

            StudioToolType.QUIZ_MAKER ->
                "Generate an engaging 4-question multiple-choice quiz about '$input' at $option difficulty. Each question must have exactly 4 options and a valid correctIndex from 0 to 3."

            StudioToolType.CODE_HELPER ->
                "Solve or fix the following coding request in $option. Provide clean, well-structured code, concise explanation points, and a complexity/performance note.\n\nRequest:\n$input"

            StudioToolType.SUMMARIZER ->
                "Summarize the following content in '$option' style with a headline, concise TL;DR, key takeaways, and practical action items.\n\nContent:\n$input"

            StudioToolType.CONTENT_WRITER ->
                "Write a compelling '$option' about the following idea. Make the hook punchy, the body authentic and ready to publish, and include relevant hashtags.\n\nIdea:\n$input"

            StudioToolType.SMART_PLANNER ->
                "Create a realistic, actionable '$option' plan for the goal below, broken into 4 to 6 clear phases/days with concrete tasks.\n\nGoal:\n$input"
        }

    private fun parseStudioResult(tool: StudioToolType, json: JSONObject): StudioResult =
        when (tool) {
            StudioToolType.TRANSLATOR -> StudioResult.Translation(
                TranslationOutput(
                    detectedLanguage = json.optString("detectedLanguage", "Auto"),
                    translatedText = json.optString("translatedText", ""),
                    pronunciation = json.optString("pronunciation", ""),
                    keyPhrases = json.optStringList("keyPhrases"),
                )
            )

            StudioToolType.QUIZ_MAKER -> {
                val arr = json.optJSONArray("questions")
                val items = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val q = arr.optJSONObject(i) ?: continue
                            val opts = q.optStringList("options")
                            val idx = q.optInt("correctIndex", 0).coerceIn(0, (opts.size - 1).coerceAtLeast(0))
                            add(
                                QuizQuestionItem(
                                    question = q.optString("question", ""),
                                    options = opts,
                                    correctIndex = idx,
                                    explanation = q.optString("explanation", ""),
                                )
                            )
                        }
                    }
                }
                StudioResult.Quiz(
                    QuizOutput(
                        topic = json.optString("topic", ""),
                        difficulty = json.optString("difficulty", ""),
                        questions = items,
                    )
                )
            }

            StudioToolType.CODE_HELPER -> StudioResult.Code(
                CodeOutput(
                    summary = json.optString("summary", ""),
                    language = json.optString("language", ""),
                    code = json.optString("code", ""),
                    explanationPoints = json.optStringList("explanationPoints"),
                    complexityNote = json.optString("complexityNote", ""),
                )
            )

            StudioToolType.SUMMARIZER -> StudioResult.Summary(
                SummaryOutput(
                    headline = json.optString("headline", ""),
                    tldr = json.optString("tldr", ""),
                    keyPoints = json.optStringList("keyPoints"),
                    actionItems = json.optStringList("actionItems"),
                )
            )

            StudioToolType.CONTENT_WRITER -> StudioResult.ContentDraft(
                ContentDraftOutput(
                    headline = json.optString("headline", ""),
                    hook = json.optString("hook", ""),
                    body = json.optString("body", ""),
                    hashtags = json.optStringList("hashtags"),
                )
            )

            StudioToolType.SMART_PLANNER -> {
                val arr = json.optJSONArray("steps")
                val steps = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            add(
                                PlanStepItem(
                                    dayOrPhase = obj.optString("dayOrPhase", "Step ${i + 1}"),
                                    focus = obj.optString("focus", ""),
                                    tasks = obj.optStringList("tasks"),
                                )
                            )
                        }
                    }
                }
                StudioResult.Plan(
                    PlanOutput(
                        goalTitle = json.optString("goalTitle", ""),
                        timeframe = json.optString("timeframe", ""),
                        overview = json.optString("overview", ""),
                        steps = steps,
                    )
                )
            }
        }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }
}
