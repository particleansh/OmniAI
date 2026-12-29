package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.AppAppearance
import com.example.core.AppearanceStore
import com.example.core.VoiceController
import com.example.core.configureAppCheck
import com.example.core.signOutUser
import com.example.data.OmniAiEngine
import com.example.data.OmniCloudRepository
import com.example.ui.OmniViewModel
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.HubScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.VisionScreen
import com.example.ui.theme.OmniAITheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

enum class OmniTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    CHAT(R.string.tab_chat, Icons.Rounded.Forum, Icons.Outlined.Forum),
    VISION(R.string.tab_vision, Icons.Rounded.ImageSearch, Icons.Outlined.ImageSearch),
    STUDIO(R.string.tab_studio, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    HUB(R.string.tab_hub, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // App Check MUST run before setContent, ViewModels, or Firebase operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        val appearanceStore = AppearanceStore(applicationContext)
        setContent {
            val appearance by appearanceStore.appearanceFlow.collectAsStateWithLifecycle(
                initialValue = AppAppearance.DARK,
            )
            val isDark = when (appearance) {
                AppAppearance.DARK -> true
                AppAppearance.LIGHT -> false
                AppAppearance.SYSTEM -> isSystemInDarkTheme()
            }
            val scope = rememberCoroutineScope()

            OmniAITheme(darkTheme = isDark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    OmniAppRoot(
                        appearance = appearance,
                        onChangeAppearance = { mode ->
                            scope.launch { appearanceStore.saveAppearance(mode) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OmniAppRoot(
    appearance: AppAppearance,
    onChangeAppearance: (AppAppearance) -> Unit,
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedOmniScaffold(
                user = user,
                appearance = appearance,
                onChangeAppearance = onChangeAppearance,
            )
        }
    }
}

@Composable
private fun AuthenticatedOmniScaffold(
    user: FirebaseUser,
    appearance: AppAppearance,
    onChangeAppearance: (AppAppearance) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val voiceController = remember(context) { VoiceController(context.applicationContext) }
    DisposableEffect(voiceController) {
        onDispose { voiceController.release() }
    }

    val viewModel: OmniViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                OmniViewModel(
                    userId = user.uid,
                    aiEngine = OmniAiEngine(),
                    cloudRepository = OmniCloudRepository(context.applicationContext),
                )
            }
        },
    )

    val chatState by viewModel.chatState.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val studioState by viewModel.studioState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val savedPromptsState by viewModel.savedPromptsState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val isListening by voiceController.isListening.collectAsStateWithLifecycle()
    val speakingMessageId by voiceController.speakingMessageId.collectAsStateWithLifecycle()
    val voiceError by voiceController.voiceError.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OmniTab.CHAT) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    LaunchedEffect(voiceError) {
        voiceError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            voiceController.clearError()
        }
    }

    val notify: (String) -> Unit = { msg ->
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        OmniTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        OmniTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        OmniTab.CHAT -> ChatScreen(
                            state = chatState,
                            voiceController = voiceController,
                            isListening = isListening,
                            speakingMessageId = speakingMessageId,
                            onSelectModel = viewModel::selectModel,
                            onSelectPersona = viewModel::selectPersona,
                            onSendMessage = viewModel::sendChatMessage,
                            onPickImage = viewModel::setPendingChatImage,
                            onNewChat = viewModel::startNewChat,
                            onDismissStatusNote = viewModel::clearStatusNote,
                            onNotify = notify,
                        )

                        OmniTab.VISION -> VisionScreen(
                            state = visionState,
                            voiceController = voiceController,
                            isListening = isListening,
                            speakingMessageId = speakingMessageId,
                            onSetBitmap = viewModel::setVisionBitmap,
                            onSetPrompt = viewModel::setVisionPrompt,
                            onAnalyze = viewModel::analyzeVisionImage,
                            onNotify = notify,
                        )

                        OmniTab.STUDIO -> StudioScreen(
                            state = studioState,
                            savedPromptsState = savedPromptsState,
                            voiceController = voiceController,
                            speakingMessageId = speakingMessageId,
                            onOpenTool = viewModel::openStudioTool,
                            onCloseTool = viewModel::closeStudioTool,
                            onUpdateInput = viewModel::updateStudioInput,
                            onSelectOption = viewModel::selectStudioOption,
                            onRunTool = viewModel::runActiveStudioTool,
                            onSelectQuizAnswer = viewModel::selectQuizAnswer,
                            onSavePrompt = viewModel::saveCustomPrompt,
                            onRunSavedPrompt = { prompt ->
                                viewModel.applyPromptToChat(prompt) {
                                    currentTab = OmniTab.CHAT
                                }
                            },
                            onDeleteSavedPrompt = viewModel::deleteSavedPrompt,
                            onNotify = notify,
                        )

                        OmniTab.HUB -> HubScreen(
                            user = user,
                            appearance = appearance,
                            conversationsState = conversationsState,
                            onChangeAppearance = onChangeAppearance,
                            onOpenConversation = { conv ->
                                viewModel.loadConversation(conv) {
                                    currentTab = OmniTab.CHAT
                                }
                            },
                            onDeleteConversation = viewModel::deleteConversation,
                            onSignOut = {
                                voiceController.stopDictation()
                                voiceController.stopSpeaking()
                                signOutUser(credentialManager, scope)
                            },
                        )
                    }
                }
            }
        }
    }
}
