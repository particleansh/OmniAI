package com.example.data

import com.google.firebase.ai.type.ThinkingLevel

enum class GeminiModelOption(
    val modelId: String,
    val displayName: String,
    val badge: String,
    val subtitle: String,
    val defaultThinking: ThinkingLevel,
) {
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        displayName = "Gemini 4 Hydrogen",
        badge = "Balanced",
        subtitle = "Flagship reasoning, code & vision",
        defaultThinking = ThinkingLevel.LOW,
    ),
    FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        displayName = "Gemini 3.5 Flash-Lite",
        badge = "Instant",
        subtitle = "Ultra-fast everyday replies",
        defaultThinking = ThinkingLevel.MINIMAL,
    ),
    FLASH_38(
        modelId = "gemini-3.8-flash",
        displayName = "Gemini 3.8 Flash",
        badge = "Creative",
        subtitle = "Rich writing & synthesis",
        defaultThinking = ThinkingLevel.LOW,
    ),
}

enum class AiPersona(
    val title: String,
    val shortLabel: String,
    val systemInstruction: String,
) {
    GENERAL(
        title = "Omni Assistant",
        shortLabel = "General",
        systemInstruction = "You are OmniAI, a sharp, helpful, and concise AI assistant powered by Google Gemini. Reply clearly in the user's language (English, Hindi, or Hinglish) with structured formatting when helpful.",
    ),
    HINGLISH_TUTOR(
        title = "Hinglish Tutor",
        shortLabel = "Hinglish",
        systemInstruction = "You are a friendly Indian mentor who explains any topic clearly in natural Hinglish (Hindi written in English script mixed with clear English technical terms). Use simple analogies and bullet steps.",
    ),
    CODE_ARCHITECT(
        title = "Code Architect",
        shortLabel = "Coding",
        systemInstruction = "You are a senior software engineer. Provide clean, idiomatic, bug-free code with brief explanations, edge cases, and complexity notes.",
    ),
    EXAM_COACH(
        title = "Exam & Study Coach",
        shortLabel = "Study",
        systemInstruction = "You are an encouraging exam preparation coach. Break down tough concepts into crisp key points, memory tricks, and practice questions.",
    ),
    CREATOR(
        title = "Content Creator",
        shortLabel = "Creator",
        systemInstruction = "You are a creative strategist for YouTube, reels, blogs, and social copy. Write punchy hooks, engaging scripts, and natural human copy.",
    ),
}

enum class StudioToolType(
    val title: String,
    val subtitle: String,
    val inputLabel: String,
    val inputHint: String,
    val optionLabel: String,
    val options: List<String>,
) {
    TRANSLATOR(
        title = "Translator",
        subtitle = "Translate with tone & guide",
        inputLabel = "Text to translate",
        inputHint = "Paste a sentence or message...",
        optionLabel = "Target language",
        options = listOf("Hindi", "Hinglish", "English", "Spanish", "French", "Japanese"),
    ),
    QUIZ_MAKER(
        title = "Quiz Maker",
        subtitle = "Interactive MCQ practice",
        inputLabel = "Topic or syllabus",
        inputHint = "e.g., Kotlin Coroutines, Indian History...",
        optionLabel = "Difficulty",
        options = listOf("Easy", "Medium", "Hard"),
    ),
    CODE_HELPER(
        title = "Code Helper",
        subtitle = "Write, fix & explain code",
        inputLabel = "Coding task or snippet",
        inputHint = "Paste buggy code or describe what to build...",
        optionLabel = "Language",
        options = listOf("Kotlin", "Python", "JavaScript", "Java", "SQL", "C++"),
    ),
    SUMMARIZER(
        title = "Smart Summary",
        subtitle = "TL;DR, insights & actions",
        inputLabel = "Notes or article text",
        inputHint = "Paste long text to condense...",
        optionLabel = "Style",
        options = listOf("Executive", "Bullet Notes", "Simple Hinglish"),
    ),
    CONTENT_WRITER(
        title = "Post Writer",
        subtitle = "Hooks, scripts & captions",
        inputLabel = "Topic or idea",
        inputHint = "e.g., Launch video for my new Android app...",
        optionLabel = "Format",
        options = listOf("YouTube Script", "Instagram Caption", "Professional Email", "LinkedIn Post"),
    ),
    SMART_PLANNER(
        title = "Smart Planner",
        subtitle = "Step-by-step action plan",
        inputLabel = "Your goal",
        inputHint = "e.g., Learn Android dev in 7 days...",
        optionLabel = "Timeframe",
        options = listOf("3 Days", "7 Days", "14 Days", "30 Days"),
    ),
}

// Structured JSON UI Models
data class TranslationOutput(
    val detectedLanguage: String,
    val translatedText: String,
    val pronunciation: String,
    val keyPhrases: List<String>,
)

data class QuizQuestionItem(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
)

data class QuizOutput(
    val topic: String,
    val difficulty: String,
    val questions: List<QuizQuestionItem>,
)

data class CodeOutput(
    val summary: String,
    val language: String,
    val code: String,
    val explanationPoints: List<String>,
    val complexityNote: String,
)

data class SummaryOutput(
    val headline: String,
    val tldr: String,
    val keyPoints: List<String>,
    val actionItems: List<String>,
)

data class ContentDraftOutput(
    val headline: String,
    val hook: String,
    val body: String,
    val hashtags: List<String>,
)

data class PlanStepItem(
    val dayOrPhase: String,
    val focus: String,
    val tasks: List<String>,
)

data class PlanOutput(
    val goalTitle: String,
    val timeframe: String,
    val overview: String,
    val steps: List<PlanStepItem>,
)

sealed interface StudioResult {
    data class Translation(val data: TranslationOutput) : StudioResult
    data class Quiz(val data: QuizOutput) : StudioResult
    data class Code(val data: CodeOutput) : StudioResult
    data class Summary(val data: SummaryOutput) : StudioResult
    data class ContentDraft(val data: ContentDraftOutput) : StudioResult
    data class Plan(val data: PlanOutput) : StudioResult
}

data class VisionPreset(
    val label: String,
    val prompt: String,
)

val VISION_PRESETS = listOf(
    VisionPreset(
        label = "Explain",
        prompt = "Explain everything important in this image clearly with key details and takeaways.",
    ),
    VisionPreset(
        label = "Solve",
        prompt = "Solve any problem, question, or equation shown in this image step by step and highlight the final answer.",
    ),
    VisionPreset(
        label = "Extract Text",
        prompt = "Extract all readable text accurately from this image while keeping clean formatting.",
    ),
    VisionPreset(
        label = "Hinglish",
        prompt = "Explain what is shown in this image in simple, easy-to-understand Hinglish.",
    ),
    VisionPreset(
        label = "Code Review",
        prompt = "Read any code, terminal output, or UI error shown in this image. Explain the issue and give the exact fix.",
    ),
)

data class GoogleCapabilityInfo(
    val title: String,
    val detail: String,
    val tag: String,
)

val FREE_GOOGLE_CAPABILITIES = listOf(
    GoogleCapabilityInfo("Gemini 4 Hydrogen", "Flagship reasoning, code & multimodal", "Free Tier"),
    GoogleCapabilityInfo("Gemini 3.5 Flash-Lite", "Ultra-fast responses & auto-failover", "Free Tier"),
    GoogleCapabilityInfo("Gemini 3.8 Flash", "Creative writing & structured synthesis", "Free Tier"),
    GoogleCapabilityInfo("Multimodal Vision", "Zero-permission Photo Picker Q&A & OCR", "Included"),
    GoogleCapabilityInfo("Structured JSON Studio", "Strict schema Translator, Quiz & Planner", "Included"),
    GoogleCapabilityInfo("Voice Input & Output", "Android SpeechRecognizer & TextToSpeech", "On-Device"),
    GoogleCapabilityInfo("Google Sign-In", "Credential Manager one-tap identity", "Firebase Auth"),
    GoogleCapabilityInfo("Cloud Firestore Sync", "Real-time chats & prompt library", "Spark Free"),
    GoogleCapabilityInfo("Firebase App Check", "Attestation protecting every AI request", "Enabled"),
)
