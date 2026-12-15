package com.bravobytes.scanico

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.bravobytes.scanico.ui.documents.DocumentsScreen
import com.bravobytes.scanico.ui.theme.ScanicoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScanicoTheme {
                DocumentsScreen()
            }
        }
    }
}
