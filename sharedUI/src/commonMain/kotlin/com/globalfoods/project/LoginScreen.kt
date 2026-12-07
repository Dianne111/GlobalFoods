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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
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
    var showPassword by remember { mutableStateOf(false) }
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
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) VisibilityOffIcon else VisibilityIcon,
                                    contentDescription = if (showPassword) "Ocultar contraseña" else "Mostrar contraseña",
                                    tint = Color.Gray
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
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
// Íconos de ojo (Material) para mostrar u ocultar la contraseña, sin depender de material-icons-extended.
private fun eyeIcon(name: String, path: String): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
        .build()

private val VisibilityIcon = eyeIcon(
    "Visibility",
    "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z"
)

private val VisibilityOffIcon = eyeIcon(
    "VisibilityOff",
    "M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2zM11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z"
)
