package me.ditom.downwind

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import me.ditom.downwind.ui.theme.DownwindTheme

@Composable
internal fun DownwindContent(@Suppress("UNUSED_PARAMETER") activity: ComponentActivity) {
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Text("Hello Android!", Modifier.padding(innerPadding))
    }
}

@Preview(showBackground = true)
@Composable
private fun GreetingPreview() {
    DownwindTheme { Text("Hello Android!") }
}
