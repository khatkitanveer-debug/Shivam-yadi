package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamBackgroundBrush
import com.example.ui.theme.ShivamBorderSilver
import com.example.ui.theme.ShivamBorderSubtle
import com.example.ui.theme.ShivamOnAccent
import com.example.ui.theme.ShivamSilverBright
import com.example.ui.theme.ShivamSilverMid
import com.example.ui.theme.ShivamSilverMuted
import com.example.ui.theme.ShivamSurfaceCard

@Composable
fun WorkspaceSetupScreen(
    userName: String,
    isSubmitting: Boolean,
    errorMessage: String?,
    onCreateShop: (String) -> Unit,
    onJoinShop: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var shopName by remember { mutableStateOf("SHIVAM Wholesale") }
    var joinCode by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ShivamBackgroundBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .widthIn(max = 520.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("setup_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        tint = ShivamSilverMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign Out", color = ShivamSilverMuted)
                }
            }

            Image(
                painter = painterResource(id = R.drawable.ic_shivam_monogram),
                contentDescription = "Shivam Monogram",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Welcome, $userName",
                style = MaterialTheme.typography.headlineMedium,
                color = ShivamSilverBright,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "अपनी दुकान शुरू करें या टीम कोड से जुड़ें",
                style = MaterialTheme.typography.bodyMedium,
                color = ShivamSilverMuted,
                textAlign = TextAlign.Center
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Option 1: Owner creates shared shop workspace
            Surface(
                color = ShivamSurfaceCard,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, ShivamBorderSilver.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Storefront,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Start New Shop (Owner)",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShivamSilverBright
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Creates your live shared database and gives you a 6-letter code for your 5–10 staff phones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamSilverMuted
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = shopName,
                        onValueChange = { shopName = it.take(60) },
                        label = { Text("Shop / Business Name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ShivamAccentCyan,
                            unfocusedBorderColor = ShivamBorderSubtle,
                            focusedTextColor = ShivamSilverBright,
                            unfocusedTextColor = ShivamSilverBright,
                            focusedLabelColor = ShivamAccentCyan,
                            unfocusedLabelColor = ShivamSilverMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shop_name_input")
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = { onCreateShop(shopName) },
                        enabled = !isSubmitting && shopName.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ShivamAccentCyan,
                            contentColor = ShivamOnAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("create_shop_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = ShivamOnAccent,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = "Create & Start SHIVAM YADI",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Option 2: Staff member joins existing shared shop via 6-char code
            Surface(
                color = ShivamSurfaceCard,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, ShivamBorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.GroupAdd,
                            contentDescription = null,
                            tint = ShivamSilverMid,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Join Staff Team (Shop Code)",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShivamSilverBright
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Enter the 6-character code from the shop owner to share the exact same live vendor orders.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamSilverMuted
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { raw ->
                            joinCode = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                        },
                        label = { Text("6-Character Shop Code (e.g. SHV482)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(letterSpacing = 4.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ShivamAccentCyan,
                            unfocusedBorderColor = ShivamBorderSubtle,
                            focusedTextColor = ShivamSilverBright,
                            unfocusedTextColor = ShivamSilverBright,
                            focusedLabelColor = ShivamAccentCyan,
                            unfocusedLabelColor = ShivamSilverMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("join_code_input")
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { onJoinShop(joinCode) },
                        enabled = !isSubmitting && joinCode.length == 6,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ShivamAccentCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("join_shop_button")
                    ) {
                        Text(
                            text = "Join Shared Shop",
                            color = ShivamAccentCyan,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}
