package me.ditom.downwind

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import me.ditom.downwind.ui.theme.DownwindTheme

@Composable
internal fun DownwindContent(@Suppress("UNUSED_PARAMETER") activity: ComponentActivity, modifier: Modifier) {
    Text("Hello Android!", modifier)
}

@Preview(showBackground = true)
@Composable
private fun GreetingPreview() {
    DownwindTheme { Text("Hello Android!") }
}
