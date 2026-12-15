package com.nga.next.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nga.next.routes.NgaAppRoot
import com.nga.next.ui.theme.NgaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as NgaApp).container
        setContent {
            NgaTheme {
                NgaAppRoot(container)
            }
        }
    }
}
