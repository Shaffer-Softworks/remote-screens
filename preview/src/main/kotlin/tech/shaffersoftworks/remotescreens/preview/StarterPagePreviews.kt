package tech.shaffersoftworks.remotescreens.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter

internal class StarterPageCases : Cases("Starter page")

@Preview(name = "Starter page", widthDp = 1280, heightDp = 800, device = "spec:width=1280dp,height=800dp,dpi=160")
@Composable
private fun StarterPagePreview(@PreviewParameter(StarterPageCases::class) sample: PreviewCase) {
    ServerDocument(sample)
}
