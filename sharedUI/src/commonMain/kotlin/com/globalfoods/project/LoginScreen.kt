package com.globalfoods.project

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import globalfoods.sharedui.generated.resources.Res
import globalfoods.sharedui.generated.resources.global_foods_logo

import com.globalfoods.project.sharedlogic.network.auth.AuthRepository
import com.globalfoods.project.sharedlogic.network.auth.LOGIN_EMPTY_MESSAGE
import com.globalfoods.project.sharedlogic.network.auth.LOGIN_INVALID_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.NO_CONNECTION_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.NO_SERVER_MESSAGE

@Composable
fun LoginScreen(
    onNavigateToRegister: () -> Unit = {},
    onLoginSuccess: () -> Unit,
    notice: String? = null,
    onNoticeShown: () -> Unit = {}
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }

    // Variables para controlar la alerta visual
    var showDialog by remember { mutableStateOf(false) }
    var dialogMessage by remember { mutableStateOf("") }
    var emptyFields by remember { mutableStateOf(false) }
    // RF-ACC-01: error de acceso que se muestra arriba del botón Ingresar.
    var loginError by remember { mutableStateOf<String?>(null) }
    // Aviso al llegar, por ejemplo "Su sesión expiró. Inicie sesión nuevamente." (CU-02).
    LaunchedEffect(notice) {
        if (notice != null) {
            dialogMessage = notice
            showDialog = true
            onNoticeShown()
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val authRepository = remember { AuthRepository() }

    val primaryBlue = Color(0xFF006699)
    val darkBlue = Color(0xFF0A2E46)
    val backgroundGradient = Brush.verticalGradient(
        colors = listOf(Color(0xFF0A4D68), Color(0xFF6FA8DC))
    )

    // Alerta que se mostrará si las credenciales fallan
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = {
                Text(
                    text = "Aviso",
                    fontWeight = FontWeight.Bold,
                    color = darkBlue
                )
            },
            text = {
                Text(text = dialogMessage)
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Aceptar", color = primaryBlue, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color.White
        )
    }

    Box(
        modifier = Modifier.fillMaxSize().background(backgroundGradient),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "¡Bienvenido a su portal\nde pedidos frescos!",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 24.dp)
            )

            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                    Image(
                        painter = painterResource(Res.drawable.global_foods_logo),
                        contentDescription = "Logo Global Foods México",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .padding(bottom = 24.dp)
                    )

                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; loginError = null },
                        placeholder = { Text("Usuario") },
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = primaryBlue) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; loginError = null },
                        placeholder = { Text("Contraseña") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = primaryBlue) },
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    if (emptyFields && (username.isBlank() || password.isBlank())) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(LOGIN_EMPTY_MESSAGE, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    loginError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        )
                    }

                    Button(
                        onClick = {
                            if (username.isNotBlank() && password.isNotBlank()) {
                                loginError = null
                                isLoading = true
                                coroutineScope.launch {
                                    val resultado = authRepository.iniciarSesion(username, password)
                                    isLoading = false

                                    resultado.fold(
                                        onSuccess = {
                                            onLoginSuccess() // Si es exitoso, avisa a App.kt para navegar
                                        },
                                        onFailure = { error ->
                                            val message = error.message ?: LOGIN_INVALID_MESSAGE
                                            // RF-ACC-01: sin servidor o sin conexión, mensaje emergente;
                                            // credenciales, cuenta inactiva o bloqueo, arriba del botón Ingresar.
                                            if (message == NO_SERVER_MESSAGE || message == NO_CONNECTION_MESSAGE) {
                                                dialogMessage = message
                                                showDialog = true
                                            } else {
                                                loginError = message
                                            }
                                        }
                                    )
                                }
                            } else {
                                // CU-01 A1: se bloquea el envío y el aviso va debajo de los campos.
                                emptyFields = true
                            }
                        },
                        enabled = !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = darkBlue),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                        } else {
                            Text("Ingresar", color = Color.White, fontSize = 16.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    TextButton(onClick = { /* ... */ }) {
                        Text("Recuperar Contraseña", color = primaryBlue, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}