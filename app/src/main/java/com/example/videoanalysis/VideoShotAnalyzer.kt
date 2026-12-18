package com.example.videoanalysis

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.calibration.ShotObservationEntity
import com.example.cushion.CushionEdge
import com.example.physics.BallState
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.spin.SpinType
import com.example.vision.BallTracker
import com.example.vision.HudDetector
import com.example.vision.ShotPhase
import com.example.vision.TableDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2

data class VideoAnalysisSummary(
    val videoName: String,
    val framesProcessed: Int,
    val activeTableFrames: Int,
    val extractedShots: List<ShotObservationEntity>,
    val skippedNonTableFrames: Int
)

/**
 * Extracts chronological Plato Pool shot observations from user-selected screen recordings
 * using Android MediaMetadataRetriever and on-device computer vision.
 */
class VideoShotAnalyzer(
    private val context: Context,
    private val geometry: TableGeometry = TableGeometry()
) {
    private val tableDetector = TableDetector()
    private val ballTracker = BallTracker(geometry)
    private val hudDetector = HudDetector(geometry)

    suspend fun analyzeVideo(
        videoUri: Uri,
        videoDisplayName: String,
        defaultSpinTag: SpinType = SpinType.SPIN_NONE,
        spinWasExplicitlyTagged: Boolean = false,
        markAsHoldout: Boolean = false,
        sampleIntervalMs: Long = 120L,
        onProgress: (Float) -> Unit = {}
    ): VideoAnalysisSummary = withContext(Dispatchers.Default) {
        tableDetector.clearCache()
        ballTracker.reset()

        val retriever = MediaMetadataRetriever()
        val extractedShots = mutableListOf<ShotObservationEntity>()
        var framesProcessed = 0
        var activeTableFrames = 0
        var skippedFrames = 0

        try {
            retriever.setDataSource(context, videoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L

            if (durationMs <= 0L) {
                return@withContext VideoAnalysisSummary(
                    videoName = videoDisplayName,
                    framesProcessed = 0,
                    activeTableFrames = 0,
                    extractedShots = emptyList(),
                    skippedNonTableFrames = 0
                )
            }

            // Cap maximum sampled frames for responsive offline analysis (~240 frames)
            val stepMs = maxOf(sampleIntervalMs, durationMs / 240L)
            var currentMs = 0L

            // Per-shot state accumulator
            var inShot = false
            var shotStartBalls: List<BallState> = emptyList()
            var shotAimDeg = 0f
            var shotPower: Float? = null
            val cueTrack = mutableListOf<Vector2>()
            var lastObjectCount = 0

            while (currentMs <= durationMs) {
                val frame = retriever.getFrameAtTime(
                    currentMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                framesProcessed++
                onProgress((currentMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f))

                if (frame != null) {
                    val bounds = tableDetector.getCachedOrDetect(frame)
                    if (bounds == null || bounds.confidence < 0.40f) {
                        skippedFrames++
                    } else {
                        activeTableFrames++
                        val tracking = ballTracker.processBitmap(frame, bounds)
                        val cue = tracking.balls.firstOrNull { it.id == 0 }
                        val hud = hudDetector.analyzeBitmap(frame, bounds, cue)

                        when (tracking.shotPhase) {
                            ShotPhase.AIMING, ShotPhase.STATIONARY -> {
                                if (!inShot && cue != null) {
                                    shotStartBalls = tracking.balls
                                    lastObjectCount = tracking.balls.count { it.id != 0 }
                                    hud.aimingDirection?.let {
                                        shotAimDeg = Math.toDegrees(atan2(it.y.toDouble(), it.x.toDouble())).toFloat()
                                    }
                                    hud.estimatedPower?.let { shotPower = it }
                                }
                            }
                            ShotPhase.IN_PROGRESS, ShotPhase.CUSHION_COLLISION, ShotPhase.BALL_COLLISION, ShotPhase.POCKETED -> {
                                if (!inShot && shotStartBalls.isNotEmpty()) {
                                    inShot = true
                                    cueTrack.clear()
                                    shotStartBalls.firstOrNull { it.id == 0 }?.let { cueTrack.add(it.position) }
                                }
                                if (inShot && cue != null) {
                                    if (cueTrack.isEmpty() || cueTrack.last().distanceTo(cue.position) > 0.015f) {
                                        cueTrack.add(cue.position)
                                    }
                                }
                            }
                            ShotPhase.NEW_SHOT_READY -> {
                                if (inShot && cueTrack.size >= 3) {
                                    val obs = buildObservationFromTrack(
                                        videoName = videoDisplayName,
                                        shotIndex = extractedShots.size + 1,
                                        startBalls = shotStartBalls,
                                        endBalls = tracking.balls,
                                        cueTrack = cueTrack.toList(),
                                        initialAimDeg = shotAimDeg,
                                        power = shotPower,
                                        spin = defaultSpinTag,
                                        spinKnown = spinWasExplicitlyTagged,
                                        previousObjectCount = lastObjectCount,
                                        isHoldout = markAsHoldout
                                    )
                                    if (obs != null) {
                                        extractedShots.add(obs)
                                    }
                                }
                                inShot = false
                                cueTrack.clear()
                                shotStartBalls = tracking.balls
                                lastObjectCount = tracking.balls.count { it.id != 0 }
                            }
                            ShotPhase.UNKNOWN -> skippedFrames++
                        }
                    }
                    frame.recycle()
                }
                currentMs += stepMs
            }
        } finally {
            retriever.release()
        }

        VideoAnalysisSummary(
            videoName = videoDisplayName,
            framesProcessed = framesProcessed,
            activeTableFrames = activeTableFrames,
            extractedShots = extractedShots,
            skippedNonTableFrames = skippedFrames
        )
    }

    private fun buildObservationFromTrack(
        videoName: String,
        shotIndex: Int,
        startBalls: List<BallState>,
        endBalls: List<BallState>,
        cueTrack: List<Vector2>,
        initialAimDeg: Float,
        power: Float?,
        spin: SpinType,
        spinKnown: Boolean,
        previousObjectCount: Int,
        isHoldout: Boolean
    ): ShotObservationEntity? {
        val cueStart = startBalls.firstOrNull { it.id == 0 } ?: return null
        val cueEnd = cueTrack.lastOrNull() ?: cueStart.position

        // Compute initial direction from first moving segment if aiming guideline wasn't captured
        val aimDeg = if (initialAimDeg != 0f) {
            initialAimDeg
        } else if (cueTrack.size >= 2) {
            val d = cueTrack[1] - cueTrack[0]
            Math.toDegrees(atan2(d.y.toDouble(), d.x.toDouble())).toFloat()
        } else 0f

        // Detect cushion vertices where velocity reverses across X or Y axis
        val edges = mutableListOf<CushionEdge>()
        val inAngles = mutableListOf<Float>()
        val outAngles = mutableListOf<Float>()

        for (i in 1 until cueTrack.size - 1) {
            val vIn = (cueTrack[i] - cueTrack[i - 1]).normalized()
            val vOut = (cueTrack[i + 1] - cueTrack[i]).normalized()
            val p = cueTrack[i]
            val edge = when {
                p.y < 0.10f && vIn.y < -0.1f && vOut.y > 0.1f -> CushionEdge.TOP
                p.y > geometry.height - 0.10f && vIn.y > 0.1f && vOut.y < -0.1f -> CushionEdge.BOTTOM
                p.x < 0.10f && vIn.x < -0.1f && vOut.x > 0.1f -> CushionEdge.LEFT
                p.x > geometry.width - 0.10f && vIn.x > 0.1f && vOut.x < -0.1f -> CushionEdge.RIGHT
                else -> null
            }
            if (edge != null) {
                edges.add(edge)
                val n = edge.inwardNormal
                val t = Vector2(-n.y, n.x)
                val aIn = Math.toDegrees(atan2(abs(vIn.dot(t)).toDouble(), abs(vIn.dot(n)).coerceAtLeast(1e-4f).toDouble())).toFloat()
                val aOut = Math.toDegrees(atan2(abs(vOut.dot(t)).toDouble(), abs(vOut.dot(n)).coerceAtLeast(1e-4f).toDouble())).toFloat()
                inAngles.add(aIn)
                outAngles.add(aOut)
            }
        }

        val endObjectCount = endBalls.count { it.id != 0 }
        val pocketed = endObjectCount < previousObjectCount
        val targetsEncoded = startBalls
            .filter { it.id != 0 }
            .joinToString(";") { "${it.id},${it.position.x},${it.position.y}" }

        return ShotObservationEntity(
            sourceVideoName = videoName,
            shotIndex = shotIndex,
            cueStartX = cueStart.position.x,
            cueStartY = cueStart.position.y,
            targetsEncoded = targetsEncoded,
            aimAngleDeg = aimDeg,
            powerNormalized = power,
            spinTypeName = spin.name,
            spinKnown = spinKnown,
            cushionSequenceCsv = edges.joinToString(",") { it.shortCode },
            incomingAnglesDegCsv = inAngles.joinToString(",") { "%.2f".format(it) },
            outgoingAnglesDegCsv = outAngles.joinToString(",") { "%.2f".format(it) },
            collisionPointX = null,
            collisionPointY = null,
            cueEndX = cueEnd.x,
            cueEndY = cueEnd.y,
            targetPocketed = pocketed,
            isHoldoutValidation = isHoldout,
            isValidatedRecord = true
        )
    }
}
