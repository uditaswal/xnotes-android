package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.platform.HandwritingProvider
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class ModelStatus(val label: Int) {
    CHECKING(R.string.hw_model_checking),
    MISSING(R.string.hw_model_help),
    DOWNLOADING(R.string.hw_model_downloading),
    READY(R.string.hw_model_ready),
    UNAVAILABLE(R.string.hw_model_download_failed),
}

/** The Full build can prepare its recognition model before the first ink conversion. */
@Composable
internal fun HandwritingModelPreference() {
    val context = LocalContext.current.applicationContext
    val engine = remember(context) { HandwritingProvider.create(context) } ?: return
    val scope = rememberCoroutineScope()
    var status by remember(engine) { mutableStateOf(ModelStatus.CHECKING) }
    LaunchedEffect(engine) {
        status = try {
            if (engine.isReady()) ModelStatus.READY else ModelStatus.MISSING
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ModelStatus.UNAVAILABLE
        }
    }

    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.hw_model_title),
            color = palette.text.toComposeColor(),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(stringResource(status.label), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        if (status == ModelStatus.MISSING || status == ModelStatus.UNAVAILABLE) {
            TextButton(onClick = {
                status = ModelStatus.DOWNLOADING
                scope.launch {
                    status = try {
                        engine.prepare()
                        ModelStatus.READY
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        ModelStatus.UNAVAILABLE
                    }
                }
            }) {
                Text(stringResource(R.string.hw_model_download), fontSize = 13.sp)
            }
        }
    }
}
