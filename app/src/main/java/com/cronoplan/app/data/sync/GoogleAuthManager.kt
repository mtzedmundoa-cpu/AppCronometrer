package com.cronoplan.app.data.sync

import android.accounts.Account
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private val Context.syncDataStore by preferencesDataStore(name = "cronoplan_sync_prefs")

data class GoogleSyncPrefs(
    val connectedEmail: String? = null,
    val lastSyncMillis: Long = 0L,
    val lastSyncMessage: String = "Sin sincronizar aún (modo local activo)"
)

class GoogleAuthManager(private val context: Context) {

    companion object {
        const val CALENDAR_SCOPE = "https://www.googleapis.com/auth/calendar"
        private const val OAUTH_SCOPE = "oauth2:$CALENDAR_SCOPE"

        private val KEY_EMAIL = stringPreferencesKey("connected_email")
        private val KEY_LAST_SYNC = longPreferencesKey("last_sync_millis")
        private val KEY_LAST_MSG = stringPreferencesKey("last_sync_message")
    }

    private val signInClient: GoogleSignInClient by lazy {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(CALENDAR_SCOPE))
            .build()
        GoogleSignIn.getClient(context, options)
    }

    val syncPrefsFlow: Flow<GoogleSyncPrefs> = context.syncDataStore.data.map { prefs ->
        GoogleSyncPrefs(
            connectedEmail = prefs[KEY_EMAIL],
            lastSyncMillis = prefs[KEY_LAST_SYNC] ?: 0L,
            lastSyncMessage = prefs[KEY_LAST_MSG] ?: "Sin sincronizar aún (modo local activo)"
        )
    }

    fun getSignInIntent(): Intent = signInClient.signInIntent

    fun getSignedInAccount(): GoogleSignInAccount? = GoogleSignIn.getLastSignedInAccount(context)

    suspend fun onSignInSuccess(account: GoogleSignInAccount) {
        context.syncDataStore.edit { prefs ->
            prefs[KEY_EMAIL] = account.email ?: "Cuenta de Google"
            prefs[KEY_LAST_MSG] = "Cuenta conectada. Listo para sincronizar."
        }
    }

    suspend fun signOut() {
        runCatching { signInClient.signOut().await() }
        context.syncDataStore.edit { prefs ->
            prefs.remove(KEY_EMAIL)
            prefs[KEY_LAST_MSG] = "Desconectado — funcionando en modo local"
        }
    }

    suspend fun updateSyncStatus(message: String, timestampMillis: Long? = null) {
        context.syncDataStore.edit { prefs ->
            prefs[KEY_LAST_MSG] = message
            if (timestampMillis != null) {
                prefs[KEY_LAST_SYNC] = timestampMillis
            }
        }
    }

    suspend fun fetchAccessToken(): String? = withContext(Dispatchers.IO) {
        val account: Account = getSignedInAccount()?.account ?: return@withContext null
        runCatching {
            GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE)
        }.getOrNull()
    }
}
