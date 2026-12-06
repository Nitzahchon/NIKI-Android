package com.niki.app

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * NIKI skeleton body motion panel.
 */
@Composable
fun NikiBodyMotionPanel() {
    val rig = remember { NikiCharacterRig.createHuman() }

    var selectedPresetId by remember {
        mutableStateOf("wave")
    }

    var isPlaying by remember {
        mutableStateOf(true)
    }

    var elapsedMs by remember {
        mutableLongStateOf(0L)
    }

    var speed by remember {
        mutableStateOf(1f)
    }

    var intensity by remember {
        mutableStateOf(1f)
    }

    LaunchedEffect(selectedPresetId) {
        elapsedMs = 0L
        isPlaying = true
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            val startedAt =
                SystemClock.elapsedRealtime() - elapsedMs

            while (true) {
                elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt
                delay(16L)
            }
        }
    }

    val pose = remember(
        rig,
        selectedPresetId,
        elapsedMs,
        speed,
        intensity
    ) {
        NikiRigMotionAdapter.evaluate(
            graph = rig,
            presetId = selectedPresetId,
            elapsedMs = elapsedMs,
            speed = speed,
            intensity = intensity
        ) ?: NikiRigMotionAdapter.apply(
            rig,
            NikiMotionEngine.evaluate(
                NikiMotionLibrary.presets.first(),
                elapsedMs,
                speed,
                intensity
            )
        )
    }

    LaunchedEffect(pose.finished) {
        if (pose.finished) isPlaying = false
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            "BODY MOTION PREVIEW",
            color = Color(0xFFFFD54F),
            fontSize = 12.sp
        )

        NikiCharacterRenderer(
            pose = pose,
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NikiMotionLibrary.presets.forEach { preset ->
                FilterChip(
                    selected = selectedPresetId == preset.id,
                    onClick = {
                        selectedPresetId = preset.id
                    },
                    label = {
                        Text(
                            preset.title,
                            fontSize = 11.sp
                        )
                    }
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (isPlaying) {
                        isPlaying = false
                    } else {
                        if (pose.finished) elapsedMs = 0L
                        isPlaying = true
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE91E8C)
                )
            ) {
                Text(if (isPlaying) "Pause" else "Play")
            }

            OutlinedButton(
                onClick = {
                    elapsedMs = 0L
                    isPlaying = false
                }
            ) {
                Text("Reset")
            }
        }

        Text(
            "Speed ${(speed * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = speed,
            onValueChange = { speed = it },
            valueRange = 0.5f..2f
        )

        Text(
            "Intensity ${(intensity * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = intensity,
            onValueChange = { intensity = it },
            valueRange = 0.25f..1.5f
        )
    }
}
