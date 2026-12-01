@file:Suppress("MagicNumber")

package tech.shaffersoftworks.remotescreens.player.ui.screens.player.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import tech.shaffersoftworks.remotescreens.player.ui.theme.RemoteScreensTheme
import tech.shaffersoftworks.remotescreens.shared.EnergyBarSeries
import tech.shaffersoftworks.remotescreens.shared.EnergyNamedSeries

private const val CHART_HEIGHT_DP = 160
private const val STACKED_CHART_HEIGHT_DP = 140
/** Absolute dp; Vico zooms this with the chart, so keep it low vs [COLUMN_COLLECTION_SPACING_DP]. */
private const val COLUMN_THICKNESS_DP = 6
private const val COLUMN_COLLECTION_SPACING_DP = 18
private const val COLUMN_CORNER_PERCENT = 20
private const val AXIS_LABEL_SIZE_SP = 12

internal val PREVIEW_ELECTRICITY_VALUES = listOf(
    0.4, 0.3, 0.2, 0.5, 0.9, 1.4, 1.8, 2.1, 1.9, 1.6, 1.3, 1.1,
    1.5, 1.7, 1.4, 1.2, 1.6, 2.0, 2.2, 1.8, 1.2, 0.9, 0.6, 0.5,
)
internal val PREVIEW_DEVICE_AC = listOf(
    0.2, 0.2, 0.1, 0.3, 0.5, 0.7, 0.9, 1.0, 0.9, 0.8, 0.6, 0.5,
    0.7, 0.8, 0.7, 0.6, 0.8, 1.0, 1.1, 0.9, 0.6, 0.4, 0.3, 0.2,
)
internal val PREVIEW_DEVICE_GARAGE = listOf(
    0.1, 0.1, 0.1, 0.1, 0.2, 0.3, 0.4, 0.4, 0.3, 0.3, 0.2, 0.2,
    0.3, 0.3, 0.2, 0.2, 0.3, 0.4, 0.4, 0.3, 0.2, 0.2, 0.1, 0.1,
)
internal val PREVIEW_DEVICE_SERIES = listOf(
    EnergyNamedSeries("Rack AC", 0xFF03A9F4, PREVIEW_DEVICE_AC),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
    EnergyNamedSeries("Garage", 0xFF795548, PREVIEW_DEVICE_GARAGE),
)

@Composable
internal fun ElectricityChart(series: EnergyBarSeries) {
    val values = series.values.ifEmpty { listOf(0.0) }

    val column = rememberLineComponent(
        fill = Fill(LocalEnergyColors.current.accent),
        thickness = COLUMN_THICKNESS_DP.dp,
        shape = RoundedCornerShape(percent = COLUMN_CORNER_PERCENT),
    )

    EnergyColumnChartHost(
        columnProvider = ColumnCartesianLayer.ColumnProvider.series(column),
        stackKeyProvider = ColumnCartesianLayer.StackKeyProvider.Grouped,
        buildModel = {
            ColumnCartesianLayerModel.build { series(values) }
        },
        updateProducer = {
            columnModel { series(values) }
        },
        producerKeys = values,
        modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT_DP.dp),
    )
}

@Composable
internal fun DevicesStackedChart(series: List<EnergyNamedSeries>) {
    val columns = remember(series) {
        series.map { named ->
            LineComponent(
                fill = Fill(Color(named.colorArgb.toInt())),
                thickness = COLUMN_THICKNESS_DP.dp,
                shape = RoundedCornerShape(percent = COLUMN_CORNER_PERCENT),
            )
        }
    }

    EnergyColumnChartHost(
        columnProvider = ColumnCartesianLayer.ColumnProvider.series(columns),
        stackKeyProvider = ColumnCartesianLayer.StackKeyProvider.Stacked,
        buildModel = {
            ColumnCartesianLayerModel.build {
                series.forEach { named ->
                    series(named.values.ifEmpty { listOf(0.0) })
                }
            }
        },
        updateProducer = {
            columnModel {
                series.forEach { named ->
                    series(named.values.ifEmpty { listOf(0.0) })
                }
            }
        },
        producerKeys = series,
        modifier = Modifier.fillMaxWidth().height(STACKED_CHART_HEIGHT_DP.dp),
    )
}

/**
 * Compose Preview does not reliably run [LaunchedEffect] / Default-dispatcher work, so Vico's
 * model-producer path stays empty there. Use a synchronous [CartesianChartModel] in inspection
 * mode; keep the producer path for the live player.
 */
@Composable
internal fun EnergyColumnChartHost(
    columnProvider: ColumnCartesianLayer.ColumnProvider,
    stackKeyProvider: ColumnCartesianLayer.StackKeyProvider,
    buildModel: () -> ColumnCartesianLayerModel,
    updateProducer: CartesianChartModelProducer.Transaction.() -> Unit,
    producerKeys: Any?,
    modifier: Modifier,
) {
    val axisLabel = rememberAxisLabelComponent(
        style = TextStyle(color = LocalEnergyColors.current.inkDim, fontSize = AXIS_LABEL_SIZE_SP.sp),
    )

    val chart = rememberCartesianChart(
        rememberColumnCartesianLayer(
            columnProvider = columnProvider,
            groupSpacing = COLUMN_COLLECTION_SPACING_DP.dp,
            stackKeyProvider = stackKeyProvider,
        ),
        startAxis = VerticalAxis.rememberStart(label = axisLabel),
        bottomAxis = HorizontalAxis.rememberBottom(label = axisLabel),
    )

    if (LocalInspectionMode.current) {
        val model = remember(producerKeys) {
            CartesianChartModel(buildModel())
        }

        CartesianChartHost(
            chart = chart,
            model = model,
            modifier = modifier,
        )
    } else {
        val modelProducer = remember { CartesianChartModelProducer() }

        LaunchedEffect(producerKeys) {
            modelProducer.runTransaction(updateProducer)
        }

        CartesianChartHost(
            chart = chart,
            modelProducer = modelProducer,
            modifier = modifier,
        )
    }
}

@Preview(name = "Electricity chart", widthDp = 520, heightDp = 184)
@Composable
private fun ElectricityChartPreview() {
    RemoteScreensTheme {
        Box(Modifier.background(LocalEnergyColors.current.card).padding(12.dp)) {
            ElectricityChart(
                series = EnergyBarSeries(
                    title = "Electricity",
                    totalKwh = 33.44,
                    labels = emptyList(),
                    values = PREVIEW_ELECTRICITY_VALUES,
                ),
            )
        }
    }
}

@Preview(name = "Devices stacked chart", widthDp = 520, heightDp = 184)
@Composable
private fun DevicesStackedChartPreview() {
    RemoteScreensTheme {
        Box(Modifier.background(LocalEnergyColors.current.card).padding(12.dp)) {
            DevicesStackedChart(series = PREVIEW_DEVICE_SERIES)
        }
    }
}

@Preview(name = "Energy column chart host", widthDp = 520, heightDp = 184)
@Composable
private fun EnergyColumnChartHostPreview() {
    RemoteScreensTheme {
        Box(Modifier.background(LocalEnergyColors.current.card).padding(12.dp)) {
            val column = rememberLineComponent(
                fill = Fill(LocalEnergyColors.current.accent),
                thickness = COLUMN_THICKNESS_DP.dp,
                shape = RoundedCornerShape(percent = COLUMN_CORNER_PERCENT),
            )

            EnergyColumnChartHost(
                columnProvider = ColumnCartesianLayer.ColumnProvider.series(column),
                stackKeyProvider = ColumnCartesianLayer.StackKeyProvider.Grouped,
                buildModel = {
                    ColumnCartesianLayerModel.build { series(PREVIEW_ELECTRICITY_VALUES) }
                },
                updateProducer = {
                    columnModel { series(PREVIEW_ELECTRICITY_VALUES) }
                },
                producerKeys = PREVIEW_ELECTRICITY_VALUES,
                modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT_DP.dp),
            )
        }
    }
}
