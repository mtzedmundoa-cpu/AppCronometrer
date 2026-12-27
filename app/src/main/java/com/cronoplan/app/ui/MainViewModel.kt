package com.cronoplan.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cronoplan.app.CronoPlanApp
import com.cronoplan.app.data.model.ActivityEntity
import com.cronoplan.app.data.repository.SyncResult
import com.cronoplan.app.data.sync.GoogleSyncPrefs
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CronoPlanApp
    private val repository = app.repository
    val authManager = app.authManager

    val activities: StateFlow<List<ActivityEntity>> = repository.visibleActivities
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val syncPrefs: StateFlow<GoogleSyncPrefs> = authManager.syncPrefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoogleSyncPrefs())

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.ensureSampleDataIfEmpty()
        }
    }

    fun saveActivity(activity: ActivityEntity) {
        viewModelScope.launch {
            repository.saveActivity(activity)
            if (authManager.getSignedInAccount() != null) {
                syncNow(silent = true)
            }
            _messages.emit("Actividad guardada y widget actualizado")
        }
    }

    fun toggleCompleted(activity: ActivityEntity) {
        viewModelScope.launch {
            repository.toggleCompleted(activity)
            if (authManager.getSignedInAccount() != null) {
                syncNow(silent = true)
            }
        }
    }

    fun pinToWidget(activity: ActivityEntity) {
        viewModelScope.launch {
            repository.pinToWidget(activity)
            val msg = if (!activity.isPinnedToWidget) {
                "Fijada en el widget de cuenta regresiva"
            } else {
                "El widget volverá a mostrar la actividad más urgente"
            }
            _messages.emit(msg)
        }
    }

    fun deleteActivity(activity: ActivityEntity) {
        viewModelScope.launch {
            repository.deleteActivity(activity)
            if (authManager.getSignedInAccount() != null) {
                syncNow(silent = true)
            }
            _messages.emit("Actividad eliminada")
        }
    }

    fun onGoogleAccountConnected(account: GoogleSignInAccount) {
        viewModelScope.launch {
            authManager.onSignInSuccess(account)
            _messages.emit("Conectado como ${account.email}")
            syncNow(silent = false)
        }
    }

    fun signOutGoogle() {
        viewModelScope.launch {
            authManager.signOut()
            _messages.emit("Cuenta de Google desconectada")
        }
    }

    fun syncNow(silent: Boolean = false) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            when (val result = repository.syncWithGoogleCalendar()) {
                is SyncResult.Success -> {
                    if (!silent) {
                        _messages.emit("Sincronizado: ${result.pushed} subidos, ${result.pulled} descargados")
                    }
                }
                is SyncResult.Error -> {
                    if (!silent) {
                        _messages.emit("Error de sincronización: ${result.message}")
                    }
                }
                SyncResult.NotSignedIn -> {
                    if (!silent) {
                        _messages.emit("Conecta tu cuenta de Google para sincronizar")
                    }
                }
            }
            _isSyncing.value = false
        }
    }
}
