package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.RjAiService
import com.example.data.RjRepository
import com.example.device.PhoneActionExecutor
import com.example.device.WakeWordEvent
import com.example.device.WakeWordEventBus
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.theme.RjAssistantTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class RjTab {
    ASSISTANT,
    TASKS,
    MEMORY
}

@Composable
fun AppRoot() {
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
        RjAssistantTheme(darkTheme = true) {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        }
    } else {
        key(user.uid) {
            val context = LocalContext.current
            val appContext = context.applicationContext
            val dbId = remember(appContext) {
                appContext.getString(R.string.firestore_database_id)
            }
            val viewModel: AssistantViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val db = FirebaseFirestore.getInstance(dbId)
                        val repo = RjRepository(db = db, auth = Firebase.auth)
                        val ai = RjAiService()
                        val executor = PhoneActionExecutor(appContext)
                        AssistantViewModel(
                            repository = repo,
                            aiService = ai,
                            actionExecutor = executor,
                            appContext = appContext,
                            defaultDisplayName = user.displayName.orEmpty()
                        )
                    }
                }
            )
            val isDark by viewModel.isDarkTheme.collectAsStateWithLifecycle()
            RjAssistantTheme(darkTheme = isDark) {
                AuthenticatedScaffold(
                    viewModel = viewModel,
                    userEmail = user.email
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedScaffold(
    viewModel: AssistantViewModel,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(RjTab.ASSISTANT) }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(viewModel) {
        WakeWordEventBus.events.collect { event ->
            if (event is WakeWordEvent.WakeTriggered) {
                selectedTab = RjTab.ASSISTANT
                viewModel.handleWakeEvent(event.command)
            }
        }
    }

    BackHandler(enabled = selectedTab != RjTab.ASSISTANT) {
        selectedTab = RjTab.ASSISTANT
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationBarItem(
                            selected = selectedTab == RjTab.ASSISTANT,
                            onClick = { selectedTab = RjTab.ASSISTANT },
                            icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                            label = { Text(stringResource(id = R.string.nav_assistant)) },
                            modifier = Modifier.testTag("nav_assistant_tab")
                        )
                        NavigationBarItem(
                            selected = selectedTab == RjTab.TASKS,
                            onClick = { selectedTab = RjTab.TASKS },
                            icon = {
                                Icon(
                                    if (selectedTab == RjTab.TASKS) Icons.Rounded.TaskAlt else Icons.Outlined.TaskAlt,
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(id = R.string.nav_tasks)) },
                            modifier = Modifier.testTag("nav_tasks_tab")
                        )
                        NavigationBarItem(
                            selected = selectedTab == RjTab.MEMORY,
                            onClick = { selectedTab = RjTab.MEMORY },
                            icon = {
                                Icon(
                                    if (selectedTab == RjTab.MEMORY) Icons.Rounded.Psychology else Icons.Outlined.Psychology,
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(id = R.string.nav_memory)) },
                            modifier = Modifier.testTag("nav_memory_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        NavigationRailItem(
                            selected = selectedTab == RjTab.ASSISTANT,
                            onClick = { selectedTab = RjTab.ASSISTANT },
                            icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                            label = { Text(stringResource(id = R.string.nav_assistant)) },
                            modifier = Modifier.testTag("rail_assistant_tab")
                        )
                        NavigationRailItem(
                            selected = selectedTab == RjTab.TASKS,
                            onClick = { selectedTab = RjTab.TASKS },
                            icon = { Icon(Icons.Rounded.TaskAlt, contentDescription = null) },
                            label = { Text(stringResource(id = R.string.nav_tasks)) },
                            modifier = Modifier.testTag("rail_tasks_tab")
                        )
                        NavigationRailItem(
                            selected = selectedTab == RjTab.MEMORY,
                            onClick = { selectedTab = RjTab.MEMORY },
                            icon = { Icon(Icons.Rounded.Psychology, contentDescription = null) },
                            label = { Text(stringResource(id = R.string.nav_memory)) },
                            modifier = Modifier.testTag("rail_memory_tab")
                        )
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    when (selectedTab) {
                        RjTab.ASSISTANT -> AssistantScreen(
                            viewModel = viewModel,
                            onRequestErrorDismiss = { viewModel.clearErrorMessage() },
                            onOpenWakeSettings = { selectedTab = RjTab.MEMORY }
                        )
                        RjTab.TASKS -> TasksScreen(viewModel = viewModel)
                        RjTab.MEMORY -> MemoryScreen(
                            viewModel = viewModel,
                            userEmail = userEmail,
                            onSignOutClick = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
