package com.example.physics

import com.example.cushion.CushionEdge
import com.example.cushion.EmpiricalCushionResponse
import com.example.spin.SpinEffectModel
import com.example.spin.SpinType
import kotlin.math.abs
import kotlin.math.max

data class CushionImpactEvent(
    val ballId: Int,
    val edge: CushionEdge,
    val position: Vector2,
    val incomingAngleDeg: Float,
    val idealOutgoingAngleDeg: Float,
    val actualOutgoingAngleDeg: Float,
    val outgoingAngleFromNormalDeg: Float,
    val deltaAngleDeg: Float,
    val speedBefore: Float,
    val speedAfter: Float,
    val timeSec: Float
)

data class BallCollisionEvent(
    val cueBallId: Int,
    val targetBallId: Int,
    val impactPoint: Vector2,
    val cueVelocityBefore: Vector2,
    val targetVelocityAfter: Vector2,
    val cutAngleDeg: Float,
    val timeSec: Float
)

data class PocketEntryEvent(
    val ballId: Int,
    val pocketId: PocketId,
    val entryPosition: Vector2,
    val centerOffsetRatio: Float,
    val speed: Float,
    val timeSec: Float
)

data class SimulationResult(
    val finalBalls: List<BallState>,
    val ballTrajectories: Map<Int, List<Vector2>>,
    val cueCushionImpacts: List<CushionImpactEvent>,
    val ballCollisions: List<BallCollisionEvent>,
    val pocketEntries: List<PocketEntryEvent>,
    val firstBallHitId: Int?,
    val cushionsBeforeFirstHit: Int,
    val distinctCushionEdgesBeforeHit: List<CushionEdge>,
    val cueScratched: Boolean,
    val durationSec: Float
)

/**
 * Sub-stepped 2D hybrid physics simulator calibrated for Plato Pool.
 * Combines continuous swept collision guards, Plato empirical cushion rebounds,
 * discrete full-strength spin physics, sliding/rolling friction, and pocket funnels.
 */
class HybridPhysicsEngine(
    private val table: TableGeometry = TableGeometry(),
    private val cushionResponse: EmpiricalCushionResponse = EmpiricalCushionResponse(),
    private val spinModel: SpinEffectModel = SpinEffectModel()
) {

    data class PhysicsConstants(
        val maxInitialSpeed: Float = 4.25f,
        val minInitialSpeed: Float = 0.65f,
        val rollingDeceleration: Float = 0.56f,
        val slidingFrictionExtra: Float = 0.16f,
        val ballRestitution: Float = 0.94f,
        val stopSpeedThreshold: Float = 0.025f,
        val timeStepSec: Float = 0.0022f,
        val maxSimTimeSec: Float = 8.0f
    )

    private val constants = PhysicsConstants()

    fun powerToSpeed(normalizedPower: Float): Float {
        val p = normalizedPower.coerceIn(0.05f, 1.0f)
        // Plato power slider feels slightly non-linear at high power
        val curved = 0.25f * p + 0.75f * p * p
        return constants.minInitialSpeed + curved * (constants.maxInitialSpeed - constants.minInitialSpeed)
    }

    fun simulateShot(
        initialBalls: List<BallState>,
        cueAimDirection: Vector2,
        normalizedPower: Float,
        cueSpin: SpinType
    ): SimulationResult {
        val dir = cueAimDirection.normalized()
        if (dir == Vector2.ZERO) {
            return SimulationResult(
                finalBalls = initialBalls,
                ballTrajectories = initialBalls.associate { it.id to listOf(it.position) },
                cueCushionImpacts = emptyList(),
                ballCollisions = emptyList(),
                pocketEntries = emptyList(),
                firstBallHitId = null,
                cushionsBeforeFirstHit = 0,
                distinctCushionEdgesBeforeHit = emptyList(),
                cueScratched = false,
                durationSec = 0f
            )
        }

        val balls = initialBalls.map { ball ->
            if (ball.id == 0) {
                ball.copy(
                    velocity = dir * powerToSpeed(normalizedPower),
                    spinState = com.example.spin.SpinState.fromType(cueSpin),
                    isPocketed = false
                )
            } else {
                ball.copy(velocity = Vector2.ZERO)
            }
        }.toMutableList()

        val trajectories = balls.associate { it.id to mutableListOf(it.position) }
        val cueCushionImpacts = mutableListOf<CushionImpactEvent>()
        val ballCollisions = mutableListOf<BallCollisionEvent>()
        val pocketEntries = mutableListOf<PocketEntryEvent>()

        var firstBallHitId: Int? = null
        var cushionsBeforeFirstHit = 0
        val cushionEdgesBeforeHit = mutableListOf<CushionEdge>()
        var cueBounceCount = 0
        var timeSec = 0f
        var stepCount = 0
        val dt = constants.timeStepSec
        val maxSteps = (constants.maxSimTimeSec / dt).toInt()

        while (stepCount < maxSteps) {
            var anyMoving = false
            for (i in balls.indices) {
                val b = balls[i]
                if (b.isPocketed) continue
                val speed = b.velocity.length()
                if (speed > constants.stopSpeedThreshold) {
                    anyMoving = true
                    break
                }
            }
            if (!anyMoving) break

            // 1. Sub-step position integration & friction
            for (i in balls.indices) {
                val b = balls[i]
                if (b.isPocketed) continue
                val speed = b.velocity.length()
                if (speed <= constants.stopSpeedThreshold) {
                    balls[i] = b.copy(velocity = Vector2.ZERO)
                    continue
                }

                val nextPos = b.position + b.velocity * dt
                val decel = constants.rollingDeceleration +
                    abs(b.spinState.verticalIntensity) * constants.slidingFrictionExtra
                val newSpeed = max(0f, speed - decel * dt)
                val newVel = (b.velocity / speed) * newSpeed
                val decayedSpin = b.spinState.decayOverTime(dt)

                balls[i] = b.copy(
                    position = nextPos,
                    velocity = newVel,
                    spinState = decayedSpin
                )
            }

            // 2. Pocket entry detection
            for (i in balls.indices) {
                val b = balls[i]
                if (b.isPocketed) continue
                val pocket = checkPocketEntry(b)
                if (pocket != null) {
                    val distToCenter = b.position.distanceTo(pocket.center)
                    val offsetRatio = (distToCenter / pocket.captureRadius).coerceIn(0f, 1f)
                    pocketEntries.add(
                        PocketEntryEvent(
                            ballId = b.id,
                            pocketId = pocket.id,
                            entryPosition = b.position,
                            centerOffsetRatio = offsetRatio,
                            speed = b.velocity.length(),
                            timeSec = timeSec
                        )
                    )
                    trajectories[b.id]?.add(pocket.center)
                    balls[i] = b.copy(
                        position = pocket.center,
                        velocity = Vector2.ZERO,
                        isPocketed = true
                    )
                }
            }

            // 3. Cushion collisions (skipping pocket mouth openings)
            for (i in balls.indices) {
                val b = balls[i]
                if (b.isPocketed) continue
                val hitEdge = detectCushionHit(b)
                if (hitEdge != null) {
                    val clampedPos = clampToEdge(b, hitEdge)
                    val bounceIndex = if (b.id == 0) cueBounceCount else 0
                    val rebound = cushionResponse.computeRebound(
                        incomingVelocity = b.velocity,
                        edge = hitEdge,
                        spinState = b.spinState,
                        bounceIndex = bounceIndex
                    )
                    val nextSpin = b.spinState.decayAfterCushion()

                    if (b.id == 0) {
                        cueBounceCount++
                        if (firstBallHitId == null) {
                            cushionsBeforeFirstHit++
                            cushionEdgesBeforeHit.add(hitEdge)
                        }
                        cueCushionImpacts.add(
                            CushionImpactEvent(
                                ballId = b.id,
                                edge = hitEdge,
                                position = clampedPos,
                                incomingAngleDeg = rebound.incomingAngleDeg,
                                idealOutgoingAngleDeg = rebound.idealOutgoingAngleDeg,
                                actualOutgoingAngleDeg = rebound.actualOutgoingAngleDeg,
                                outgoingAngleFromNormalDeg = rebound.outgoingAngleFromNormalDeg,
                                deltaAngleDeg = rebound.deltaAngleDeg,
                                speedBefore = b.velocity.length(),
                                speedAfter = rebound.outgoingVelocity.length(),
                                timeSec = timeSec
                            )
                        )
                    }

                    balls[i] = b.copy(
                        position = clampedPos,
                        velocity = rebound.outgoingVelocity,
                        spinState = nextSpin
                    )
                }
            }

            // 4. Ball-to-ball collisions
            for (i in 0 until balls.size) {
                val a = balls[i]
                if (a.isPocketed) continue
                for (j in i + 1 until balls.size) {
                    val b = balls[j]
                    if (b.isPocketed) continue

                    val delta = b.position - a.position
                    val minDist = a.radius + b.radius
                    val dist = delta.length()
                    if (dist < minDist && dist > 1e-6f) {
                        val normal = delta / dist
                        val relVel = a.velocity - b.velocity
                        val velAlongNormal = relVel.dot(normal)

                        // Positional separation to prevent sticking
                        val overlap = minDist - dist
                        val sep = normal * (overlap * 0.505f)
                        val posA = a.position - sep
                        val posB = b.position + sep

                        if (velAlongNormal > 0f) {
                            val impulseScalar = velAlongNormal * (1f + constants.ballRestitution) * 0.5f
                            var newVelA = a.velocity - normal * impulseScalar
                            var newVelB = b.velocity + normal * impulseScalar

                            // Apply cue-ball spin effects on collision
                            if (a.id == 0) {
                                val followDraw = spinModel.postCollisionVerticalImpulse(
                                    cuePreVelocity = a.velocity,
                                    impactNormal = normal,
                                    spinState = a.spinState
                                )
                                newVelA += followDraw
                                val throwRad = spinModel.objectBallThrowAngleRad(a.spinState)
                                newVelB = newVelB.rotated(throwRad)

                                if (firstBallHitId == null) {
                                    firstBallHitId = b.id
                                }
                                val cutAngleDeg = Math.toDegrees(
                                    kotlin.math.acos(
                                        a.velocity.normalized().dot(normal).coerceIn(-1f, 1f).toDouble()
                                    )
                                ).toFloat()
                                ballCollisions.add(
                                    BallCollisionEvent(
                                        cueBallId = a.id,
                                        targetBallId = b.id,
                                        impactPoint = posA + normal * a.radius,
                                        cueVelocityBefore = a.velocity,
                                        targetVelocityAfter = newVelB,
                                        cutAngleDeg = cutAngleDeg,
                                        timeSec = timeSec
                                    )
                                )
                            } else if (b.id == 0) {
                                val invNormal = -normal
                                val followDraw = spinModel.postCollisionVerticalImpulse(
                                    cuePreVelocity = b.velocity,
                                    impactNormal = invNormal,
                                    spinState = b.spinState
                                )
                                newVelB += followDraw
                                val throwRad = spinModel.objectBallThrowAngleRad(b.spinState)
                                newVelA = newVelA.rotated(throwRad)

                                if (firstBallHitId == null) {
                                    firstBallHitId = a.id
                                }
                                val cutAngleDeg = Math.toDegrees(
                                    kotlin.math.acos(
                                        b.velocity.normalized().dot(invNormal).coerceIn(-1f, 1f).toDouble()
                                    )
                                ).toFloat()
                                ballCollisions.add(
                                    BallCollisionEvent(
                                        cueBallId = b.id,
                                        targetBallId = a.id,
                                        impactPoint = posB + invNormal * b.radius,
                                        cueVelocityBefore = b.velocity,
                                        targetVelocityAfter = newVelA,
                                        cutAngleDeg = cutAngleDeg,
                                        timeSec = timeSec
                                    )
                                )
                            }

                            balls[i] = a.copy(
                                position = posA,
                                velocity = newVelA,
                                spinState = a.spinState.copy(verticalIntensity = a.spinState.verticalIntensity * 0.25f)
                            )
                            balls[j] = b.copy(
                                position = posB,
                                velocity = newVelB,
                                spinState = b.spinState.copy(verticalIntensity = b.spinState.verticalIntensity * 0.25f)
                            )
                        } else {
                            balls[i] = a.copy(position = posA)
                            balls[j] = b.copy(position = posB)
                        }
                    }
                }
            }

            // Record sparse trajectory waypoints every ~6 steps
            if (stepCount % 6 == 0) {
                for (b in balls) {
                    if (!b.isPocketed) {
                        val list = trajectories[b.id]
                        if (list != null && (list.isEmpty() || list.last().distanceTo(b.position) > 0.012f)) {
                            list.add(b.position)
                        }
                    }
                }
            }

            timeSec += dt
            stepCount++
        }

        // Append final resting points
        for (b in balls) {
            if (!b.isPocketed) {
                val list = trajectories[b.id]
                if (list != null && (list.isEmpty() || list.last().distanceTo(b.position) > 0.002f)) {
                    list.add(b.position)
                }
            }
        }

        val cueScratched = pocketEntries.any { it.ballId == 0 }
        return SimulationResult(
            finalBalls = balls,
            ballTrajectories = trajectories,
            cueCushionImpacts = cueCushionImpacts,
            ballCollisions = ballCollisions,
            pocketEntries = pocketEntries,
            firstBallHitId = firstBallHitId,
            cushionsBeforeFirstHit = cushionsBeforeFirstHit,
            distinctCushionEdgesBeforeHit = cushionEdgesBeforeHit,
            cueScratched = cueScratched,
            durationSec = timeSec
        )
    }

    private fun checkPocketEntry(ball: BallState): Pocket? {
        for (pocket in table.pockets) {
            if (ball.position.distanceTo(pocket.center) <= pocket.captureRadius) {
                return pocket
            }
        }
        return null
    }

    private fun detectCushionHit(ball: BallState): CushionEdge? {
        if (table.isNearPocketMouth(ball.position) != null) return null
        val r = ball.radius
        return when {
            ball.position.y <= r && ball.velocity.y < 0f -> CushionEdge.TOP
            ball.position.y >= table.height - r && ball.velocity.y > 0f -> CushionEdge.BOTTOM
            ball.position.x <= r && ball.velocity.x < 0f -> CushionEdge.LEFT
            ball.position.x >= table.width - r && ball.velocity.x > 0f -> CushionEdge.RIGHT
            else -> null
        }
    }

    private fun clampToEdge(ball: BallState, edge: CushionEdge): Vector2 {
        val r = ball.radius
        return when (edge) {
            CushionEdge.TOP -> ball.position.copy(y = r)
            CushionEdge.BOTTOM -> ball.position.copy(y = table.height - r)
            CushionEdge.LEFT -> ball.position.copy(x = r)
            CushionEdge.RIGHT -> ball.position.copy(x = table.width - r)
        }
    }
}
