package com.example.recordatoriosapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.recordatoriosapp.data.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isCheckingSession: Boolean = true,
    val isLoading: Boolean = false,
    val isAuthenticated: Boolean = false,
    val userUid: String? = null,
    val userEmail: String? = null,
    val errorMessage: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository = AuthRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        observeSession()
    }

    private fun observeSession() {
        viewModelScope.launch {
            authRepository.observeAuthState().collect { user ->
                _uiState.update {
                    it.copy(
                        isCheckingSession = false,
                        isAuthenticated = user != null,
                        userUid = user?.uid,
                        userEmail = user?.email
                    )
                }
            }
        }
    }

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Ingresa tu correo y contraseña.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authRepository.signIn(email, password)
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = traducirErrorAuth(error.message)
                        )
                    }
                }
            )
        }
    }

    fun signUp(email: String, password: String) {
        if (email.isBlank() || !email.contains("@")) {
            _uiState.update { it.copy(errorMessage = "Ingresa un correo electrónico válido.") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "La contraseña debe tener al menos 6 caracteres.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authRepository.signUp(email, password)
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = traducirErrorAuth(error.message)
                        )
                    }
                }
            )
        }
    }

    fun signOut() {
        authRepository.signOut()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun traducirErrorAuth(rawMessage: String?): String {
        val msg = rawMessage.orEmpty()
        return when {
            msg.contains("badly formatted", ignoreCase = true) ->
                "El formato del correo no es válido."
            msg.contains("invalid-credential", ignoreCase = true) ||
                    msg.contains("incorrect", ignoreCase = true) ||
                    msg.contains("no user record", ignoreCase = true) ->
                "Correo o contraseña incorrectos."
            msg.contains("already in use", ignoreCase = true) ->
                "Este correo ya está registrado."
            msg.contains("network error", ignoreCase = true) ->
                "Sin conexión a internet. Revisa tu red e intenta nuevamente."
            else -> "Error de autenticación. Intenta nuevamente."
        }
    }
}