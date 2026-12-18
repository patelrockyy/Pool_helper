package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.ranking.RankedSolution
import com.example.solver.ShotObjective
import com.example.ui.SandboxPreset
import com.example.ui.SandboxState
import com.example.ui.theme.ChalkIvory
import com.example.ui.theme.CueGold
import com.example.ui.theme.EmeraldFelt
import com.example.ui.theme.ObsidianSlate
import com.example.ui.theme.TrajectoryCoral
import com.example.ui.theme.TrajectoryCyan

@Composable
fun SandboxScreen(
    sandbox: SandboxState,
    onSelectPreset: (SandboxPreset) -> Unit,
    onSelectObjective: (ShotObjective?) -> Unit,
    onMoveBall: (Int, Vector2) -> Unit,
    onSolve: () -> Unit,
    onSelectSolution: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSolution = sandbox.solutions.getOrNull(sandbox.selectedSolutionIndex)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Interactive Plato Physics Sandbox",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Drag any ball on the table and tap Solve to inspect Normal, Kickshot, Epic 3+ Cushion, and Trickshot paths.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Preset selector row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SandboxPreset.entries.forEach { preset ->
                FilterChip(
                    selected = sandbox.selectedPreset == preset,
                    onClick = { onSelectPreset(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("preset_${preset.name.lowercase()}")
                )
            }
        }

        // Objective override chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val objectives = listOf(
                ShotObjective.AUTOMATIC,
                ShotObjective.NORMAL,
                ShotObjective.KICKSHOT,
                ShotObjective.EPIC_SHOT,
                ShotObjective.TRICKSHOT_BANK,
                ShotObjective.TRICKSHOT_COMBO
            )
            objectives.forEach { obj ->
                FilterChip(
                    selected = (sandbox.objectiveOverride ?: ShotObjective.AUTOMATIC) == obj,
                    onClick = { onSelectObjective(obj) },
                    label = { Text(obj.shortLabel) }
                )
            }
        }

        // Interactive 1:2 Portrait Plato Table Canvas
        InteractivePoolTableCanvas(
            balls = sandbox.balls,
            solution = activeSolution,
            onMoveBall = onMoveBall,
            onDragEnd = onSolve,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .fillMaxWidth(0.76f)
                .aspectRatio(0.52f)
        )

        if (sandbox.isSolving) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Button(
            onClick = onSolve,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("sandbox_solve_button")
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("SOLVE TRAJECTORY (${sandbox.solveDurationMs} ms)")
        }

        // Active Solution Telemetry Card
        if (activeSolution == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Text(
                    text = "No valid pocket trajectory found for this objective & ball layout. Try moving a ball or switching to Automatic/Kickshot.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            SolutionTelemetryCard(
                solution = activeSolution,
                index = sandbox.selectedSolutionIndex,
                total = sandbox.solutions.size,
                onPrev = {
                    val prev = if (sandbox.selectedSolutionIndex == 0) sandbox.solutions.lastIndex
                    else sandbox.selectedSolutionIndex - 1
                    onSelectSolution(prev)
                },
                onNext = {
                    val next = (sandbox.selectedSolutionIndex + 1) % sandbox.solutions.size
                    onSelectSolution(next)
                }
            )
        }
    }
}

@Composable
private fun InteractivePoolTableCanvas(
    balls: List<BallState>,
    solution: RankedSolution?,
    onMoveBall: (Int, Vector2) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val geometry = remember { TableGeometry() }
    var draggedBallId by remember { mutableStateOf<Int?>(null) }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(balls) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val pad = size.height * 0.08f
                            val feltW = size.width - 2f * pad
                            val feltH = size.height - 2f * pad
                            val normTouch = Vector2(
                                ((offset.x - pad) / feltW) * geometry.width,
                                ((offset.y - pad) / feltH) * geometry.height
                            )
                            val closest = balls.minByOrNull { it.position.distanceTo(normTouch) }
                            draggedBallId = if (closest != null && closest.position.distanceTo(normTouch) < 0.14f) {
                                closest.id
                            } else null
                        },
                        onDrag = { change, _ ->
                            val id = draggedBallId ?: return@detectDragGestures
                            change.consume()
                            val pad = size.height * 0.08f
                            val feltW = size.width - 2f * pad
                            val feltH = size.height - 2f * pad
                            val normPos = Vector2(
                                ((change.position.x - pad) / feltW) * geometry.width,
                                ((change.position.y - pad) / feltH) * geometry.height
                            )
                            onMoveBall(id, normPos)
                        },
                        onDragEnd = {
                            if (draggedBallId != null) {
                                draggedBallId = null
                                onDragEnd()
                            }
                        }
                    )
                }
        ) {
            val pad = size.height * 0.08f
            val feltW = size.width - 2f * pad
            val feltH = size.height - 2f * pad

            fun toPx(v: Vector2) = Offset(
                pad + (v.x / geometry.width) * feltW,
                pad + (v.y / geometry.height) * feltH
            )

            // Outer rail frame
            drawRoundRect(
                color = Color(0xFF1F2D36),
                cornerRadius = CornerRadius(24f, 24f),
                size = size
            )
            // Felt bed
            drawRoundRect(
                color = EmeraldFelt.copy(alpha = 0.85f),
                topLeft = Offset(pad, pad),
                size = Size(feltW, feltH),
                cornerRadius = CornerRadius(12f, 12f)
            )
            // Rail cushion inner line
            drawRoundRect(
                color = Color(0xFF0A4732),
                topLeft = Offset(pad, pad),
                size = Size(feltW, feltH),
                cornerRadius = CornerRadius(12f, 12f),
                style = Stroke(width = 4f)
            )

            // 6 Pockets
            geometry.pockets.forEach { pocket ->
                val center = toPx(pocket.center)
                val rPx = (pocket.captureRadius / geometry.width) * feltW
                drawCircle(color = ObsidianSlate, radius = rPx, center = center)
                if (solution?.candidate?.targetPocket == pocket.id) {
                    drawCircle(
                        color = Color(0xFF22C55E),
                        radius = rPx * 1.25f,
                        center = center,
                        style = Stroke(width = 4f)
                    )
                }
            }

            // Trajectory paths
            if (solution != null) {
                val sim = solution.candidate.simulation
                val cuePts = sim.ballTrajectories[0].orEmpty()
                if (cuePts.size >= 2) {
                    val path = Path().apply {
                        val p0 = toPx(cuePts.first())
                        moveTo(p0.x, p0.y)
                        cuePts.drop(1).forEach { pt ->
                            val px = toPx(pt)
                            lineTo(px.x, px.y)
                        }
                    }
                    drawPath(path, color = TrajectoryCyan, style = Stroke(width = 5f))
                }

                val objPts = sim.ballTrajectories[solution.candidate.targetBallId].orEmpty()
                if (objPts.size >= 2) {
                    val path = Path().apply {
                        val p0 = toPx(objPts.first())
                        moveTo(p0.x, p0.y)
                        objPts.drop(1).forEach { pt ->
                            val px = toPx(pt)
                            lineTo(px.x, px.y)
                        }
                    }
                    drawPath(
                        path,
                        color = CueGold,
                        style = Stroke(
                            width = 5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                        )
                    )
                }

                // Cushion bounce dots
                sim.cueCushionImpacts.forEach { impact ->
                    drawCircle(
                        color = TrajectoryCoral,
                        radius = 7f,
                        center = toPx(impact.position)
                    )
                }

                // Ghost-ball circle
                solution.candidate.ghostBallPosition?.let { ghost ->
                    val rPx = (geometry.ballRadius / geometry.width) * feltW
                    drawCircle(
                        color = ChalkIvory.copy(alpha = 0.85f),
                        radius = rPx,
                        center = toPx(ghost),
                        style = Stroke(
                            width = 3f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                        )
                    )
                }
            }

            // Draw balls
            val ballRadiusPx = (geometry.ballRadius / geometry.width) * feltW
            balls.forEach { ball ->
                val center = toPx(ball.position)
                val ballColor = when (ball.group) {
                    BallGroup.CUE -> ChalkIvory
                    BallGroup.EIGHT -> Color(0xFF111827)
                    else -> when (ball.id % 5) {
                        1 -> Color(0xFFEAB308)
                        2 -> Color(0xFF2563EB)
                        3 -> Color(0xFFDC2626)
                        4 -> Color(0xFF9333EA)
                        else -> Color(0xFFF97316)
                    }
                }
                drawCircle(color = ballColor, radius = ballRadiusPx, center = center)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.35f),
                    radius = ballRadiusPx,
                    center = center,
                    style = Stroke(width = 2f)
                )
            }
        }
    }
}

@Composable
private fun SolutionTelemetryCard(
    solution: RankedSolution,
    index: Int,
    total: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val c = solution.candidate
    val cushionSeq = if (c.cushionSequence.isEmpty()) {
        "Direct (0 cushions)"
    } else {
        "${c.simulation.cushionsBeforeFirstHit} cushion(s): ${c.cushionSequence.joinToString(" -> ") { it.label }}"
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${c.category.label} (${index + 1}/$total)",
                    style = MaterialTheme.typography.titleMedium
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${solution.confidencePercent}% • ${solution.truthStatus.badgeText}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Target: Ball #${c.targetBallId} -> ${c.targetPocket.label} • Cut ${c.cutAngleDeg.toInt()}°",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Cushions: $cushionSeq",
                style = MaterialTheme.typography.bodyMedium,
                color = TrajectoryCyan
            )
            Text(
                text = "Recommended Spin: ${c.recommendedSpin.label}   |   Power: ${(c.recommendedPower * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = CueGold
            )

            if (total > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPrev,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("< Previous Alt")
                    }
                    OutlinedButton(
                        onClick = onNext,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Next Alt >")
                    }
                }
            }
        }
    }
}
