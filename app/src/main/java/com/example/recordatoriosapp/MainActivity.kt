package com.example.recordatoriosapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.recordatoriosapp.data.AppDatabase
import com.example.recordatoriosapp.data.AuthRepository
import com.example.recordatoriosapp.data.FirestoreReminderDataSource
import com.example.recordatoriosapp.data.NetworkMonitor
import com.example.recordatoriosapp.data.RoomRecordatoriosRepository
import com.example.recordatoriosapp.data.UserPreferencesRepository
import com.example.recordatoriosapp.data.userPreferencesDataStore
import com.example.recordatoriosapp.navigation.RecordatoriosNavHost
import com.example.recordatoriosapp.ui.screens.AuthScreen
import com.example.recordatoriosapp.ui.theme.RecordatoriosAppTheme
import com.example.recordatoriosapp.viewmodel.AuthViewModel
import com.example.recordatoriosapp.viewmodel.RecordatoriosViewModel
import com.example.recordatoriosapp.viewmodel.SettingsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val preferencesRepository = UserPreferencesRepository(
            applicationContext.userPreferencesDataStore
        )

        val database = AppDatabase.getInstance(applicationContext)
        val authRepository = AuthRepository()
        val firestoreDataSource = FirestoreReminderDataSource()
        val recordatoriosRepository = RoomRecordatoriosRepository(
            reminderDao = database.reminderDao(),
            authRepository = authRepository,
            firestoreDataSource = firestoreDataSource
        )
        val networkMonitor = NetworkMonitor(applicationContext)

        setContent {
            val authViewModel: AuthViewModel = viewModel()
            val authState by authViewModel.uiState.collectAsStateWithLifecycle()

            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.provideFactory(preferencesRepository)
            )
            val recordatoriosViewModel: RecordatoriosViewModel = viewModel(
                factory = RecordatoriosViewModel.provideFactory(
                    repository = recordatoriosRepository,
                    networkMonitor = networkMonitor,
                    authRepository = authRepository
                )
            )
            val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()

            RecordatoriosAppTheme(darkTheme = preferences.darkModeEnabled) {
                when {
                    authState.isCheckingSession -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    !authState.isAuthenticated -> {
                        AuthScreen(
                            uiState = authState,
                            onSignIn = { email, pass -> authViewModel.signIn(email, pass) },
                            onSignUp = { email, pass -> authViewModel.signUp(email, pass) },
                            onClearError = { authViewModel.clearError() }
                        )
                    }

                    else -> {
                        RecordatoriosNavHost(
                            settingsViewModel = settingsViewModel,
                            viewModel = recordatoriosViewModel,
                            userEmail = authState.userEmail,
                            onSignOut = { authViewModel.signOut() }
                        )
                    }
                }
            }
        }
    }
}