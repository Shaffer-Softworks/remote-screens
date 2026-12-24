package tech.shaffersoftworks.remotescreens.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter

internal class PanelStyleCases : Cases("Panel style")

@Preview(name = "Panel style", widthDp = 1280, heightDp = 800, device = "spec:width=1280dp,height=800dp,dpi=160")
@Composable
private fun PanelStylePreview(@PreviewParameter(PanelStyleCases::class) sample: PreviewCase) {
    ServerDocument(sample)
}
