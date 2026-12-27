package com.cronoplan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cronoplan.app.data.model.ActivityEntity
import com.cronoplan.app.ui.MainViewModel
import com.cronoplan.app.ui.components.ActivityEditorSheet
import com.cronoplan.app.ui.screens.CalendarScreen
import com.cronoplan.app.ui.screens.CountdownDashboardScreen
import com.cronoplan.app.ui.screens.SyncSettingsScreen
import com.cronoplan.app.ui.theme.CronoPlanTheme
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CronoPlanTheme {
                CronoPlanRoot()
            }
        }
    }
}

@Composable
private fun CronoPlanRoot(viewModel: MainViewModel = viewModel()) {
    val activities by viewModel.activities.collectAsStateWithLifecycle()
    val syncPrefs by viewModel.syncPrefs.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showEditor by remember { mutableStateOf(false) }
    var editingActivity by remember { mutableStateOf<ActivityEntity?>(null) }
    var editorDefaultDate by remember { mutableStateOf<LocalDate?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            if (account != null) {
                viewModel.onGoogleAccountConnected(account)
            }
        } catch (e: ApiException) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    "No se pudo iniciar sesión en Google (código ${e.statusCode}). Revisa tu OAuth Client ID en Google Cloud."
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.Timer, contentDescription = null) },
                    label = { Text("Regresivo") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.CalendarMonth, contentDescription = null) },
                    label = { Text("Calendario") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Filled.CloudSync, contentDescription = null) },
                    label = { Text("Google y Widget") }
                )
            }
        },
        floatingActionButton = {
            if (selectedTab != 2) {
                FloatingActionButton(
                    onClick = {
                        editingActivity = null
                        editorDefaultDate = null
                        showEditor = true
                    }
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Nueva actividad")
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> CountdownDashboardScreen(
                    activities = activities,
                    onEditActivity = { act ->
                        editingActivity = act
                        editorDefaultDate = null
                        showEditor = true
                    },
                    onToggleCompleted = viewModel::toggleCompleted,
                    onPinToWidget = viewModel::pinToWidget
                )
                1 -> CalendarScreen(
                    activities = activities,
                    onEditActivity = { act ->
                        editingActivity = act
                        editorDefaultDate = null
                        showEditor = true
                    },
                    onCreateForDate = { date ->
                        editingActivity = null
                        editorDefaultDate = date
                        showEditor = true
                    }
                )
                2 -> SyncSettingsScreen(
                    syncPrefs = syncPrefs,
                    isSyncing = isSyncing,
                    onConnectGoogle = {
                        googleSignInLauncher.launch(viewModel.authManager.getSignInIntent())
                    },
                    onDisconnectGoogle = viewModel::signOutGoogle,
                    onSyncNow = { viewModel.syncNow(silent = false) },
                    onShowMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        }
    }

    if (showEditor) {
        ActivityEditorSheet(
            initialActivity = editingActivity,
            defaultDate = editorDefaultDate,
            onDismiss = { showEditor = false },
            onSave = viewModel::saveActivity,
            onDelete = if (editingActivity != null) viewModel::deleteActivity else null
        )
    }
}
