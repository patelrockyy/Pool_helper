package com.example

import android.graphics.Color
import com.example.calibration.CalibrationMaturity
import com.example.calibration.PhysicsFitter
import com.example.calibration.ShotObservationEntity
import com.example.cushion.CushionEdge
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.HybridPhysicsEngine
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.ranking.ShotRanker
import com.example.solver.DetectedShotCategory
import com.example.solver.ShotObjective
import com.example.solver.ShotSolver
import com.example.solver.SolverConfig
import com.example.spin.SpinState
import com.example.spin.SpinType
import com.example.vision.BallTracker
import com.example.vision.TableDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlatoPhysicsAndSolverTest {

    private val table = TableGeometry()
    private val engine = HybridPhysicsEngine(table)
    private val solver = ShotSolver(table, engine)
    private val ranker = ShotRanker(engine)

    @Test
    fun `spin types are strictly the 5 discrete full-strength settings`() {
        assertEquals(5, SpinType.entries.size)
        assertEquals(
            setOf(
                SpinType.SPIN_NONE,
                SpinType.SPIN_LEFT,
                SpinType.SPIN_RIGHT,
                SpinType.SPIN_TOP,
                SpinType.SPIN_BACK
            ),
            SpinType.entries.toSet()
        )
    }

    @Test
    fun `empirical cushion response models angle deviation and sidespin shift`() {
        val cushion = EmpiricalCushionResponse()
        val incoming = Vector2(1.4f, -1.4f) // 45 deg into TOP cushion
        val noSpin = cushion.computeRebound(incoming, CushionEdge.TOP, SpinState.fromType(SpinType.SPIN_NONE), 0)
        val leftSpin = cushion.computeRebound(incoming, CushionEdge.TOP, SpinState.fromType(SpinType.SPIN_LEFT), 0)
        val rightSpin = cushion.computeRebound(incoming, CushionEdge.TOP, SpinState.fromType(SpinType.SPIN_RIGHT), 0)

        // Non-zero angle deviation vs ideal geometric reflection
        assertTrue("Expected non-zero deltaAngleDeg", abs(noSpin.deltaAngleDeg) > 0.5f)
        // Left & right sidespin shift outgoing trajectories in opposite directions
        assertTrue(leftSpin.outgoingVelocity.x != rightSpin.outgoingVelocity.x)
        // Outgoing ball stays inside table (positive y away from TOP edge)
        assertTrue(noSpin.outgoingVelocity.y > 0f)
    }

    @Test
    fun `topspin follows forward and backspin draws backward after straight collision`() {
        val balls = listOf(
            BallState(0, Vector2(0.55f, 0.5f), group = BallGroup.CUE),
            BallState(1, Vector2(1.05f, 0.5f), group = BallGroup.TARGET)
        )
        val topSim = engine.simulateShot(balls, Vector2(1f, 0f), 0.36f, SpinType.SPIN_TOP)
        val backSim = engine.simulateShot(balls, Vector2(1f, 0f), 0.36f, SpinType.SPIN_BACK)

        val cueTopX = topSim.finalBalls.first { it.id == 0 }.position.x
        val cueBackX = backSim.finalBalls.first { it.id == 0 }.position.x
        assertTrue("Topspin ($cueTopX) should finish farther forward than backspin ($cueBackX)", cueTopX > cueBackX + 0.15f)
    }

    @Test
    fun `normal shot solver pockets straight and cut targets cleanly`() {
        val balls = listOf(
            BallState(0, Vector2(0.50f, 0.50f), group = BallGroup.CUE),
            BallState(1, Vector2(1.40f, 0.30f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(balls, SolverConfig(objective = ShotObjective.NORMAL))
        assertTrue("Expected valid normal shot solution", candidates.isNotEmpty())
        val top = ranker.rank(candidates, balls, CalibrationMaturity.UNCALIBRATED_PRIOR).first()
        assertEquals(DetectedShotCategory.NORMAL, top.candidate.category)
        assertEquals(0, top.candidate.simulation.cushionsBeforeFirstHit)
        assertTrue(top.candidate.simulation.pocketEntries.any { it.ballId == 1 })
    }

    @Test
    fun `kickshot solver routes cue ball off at least one cushion when direct path is blocked`() {
        val balls = listOf(
            BallState(0, Vector2(0.35f, 0.60f), group = BallGroup.CUE),
            BallState(8, Vector2(0.90f, 0.48f), group = BallGroup.EIGHT),
            BallState(9, Vector2(0.90f, 0.62f), group = BallGroup.TARGET),
            BallState(1, Vector2(1.60f, 0.25f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(
            balls,
            SolverConfig(objective = ShotObjective.KICKSHOT, preferredTargetBallId = 1)
        )
        assertTrue("Expected valid kickshot solution", candidates.isNotEmpty())
        assertTrue(
            candidates.all {
                it.simulation.cushionsBeforeFirstHit >= 1 &&
                    it.simulation.firstBallHitId == 1 &&
                    !it.simulation.cueScratched
            }
        )
    }

    @Test
    fun `epic shot solver enforces at least 3 cushion contacts before hitting target`() {
        val balls = listOf(
            BallState(0, Vector2(0.36f, 0.28f), group = BallGroup.CUE),
            BallState(1, Vector2(1.66f, 0.80f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(
            balls,
            SolverConfig(objective = ShotObjective.EPIC_SHOT, preferredTargetBallId = 1)
        )
        assertTrue("Expected valid 3+ cushion Epic Shot solution", candidates.isNotEmpty())
        for (c in candidates) {
            assertTrue(
                "Epic shot must hit >= 3 cushions before target",
                c.simulation.cushionsBeforeFirstHit >= 3
            )
            assertEquals(1, c.simulation.firstBallHitId)
            assertFalse(c.simulation.cueScratched)
            assertTrue(c.simulation.pocketEntries.any { it.ballId == 1 })
        }
    }

    @Test
    fun `calibration fitter never declares validated without out-of-sample holdout shots`() {
        val fitter = PhysicsFitter()
        val emptyFit = fitter.fitAndValidate(emptyList())
        assertEquals(CalibrationMaturity.UNCALIBRATED_PRIOR, emptyFit.maturity)

        val trainOnly = (1..6).map { idx ->
            ShotObservationEntity(
                sourceVideoName = "clip1.mp4",
                shotIndex = idx,
                cueStartX = 0.4f,
                cueStartY = 0.5f,
                targetsEncoded = "1,1.4,0.3",
                aimAngleDeg = -35f,
                powerNormalized = 0.65f,
                spinTypeName = SpinType.SPIN_NONE.name,
                spinKnown = true,
                cushionSequenceCsv = "T",
                incomingAnglesDegCsv = "45.0",
                outgoingAnglesDegCsv = "41.5",
                collisionPointX = null,
                collisionPointY = null,
                cueEndX = 1.2f,
                cueEndY = 0.7f,
                targetPocketed = true,
                isHoldoutValidation = false,
                isValidatedRecord = true
            )
        }
        val fitWithoutHoldout = fitter.fitAndValidate(trainOnly)
        assertEquals(CalibrationMaturity.EMPIRICALLY_FITTED, fitWithoutHoldout.maturity)
        assertEquals(0, fitWithoutHoldout.holdoutCount)
    }

    @Test
    fun `vision detector locates felt table and cue plus object ball from synthetic frame`() {
        val w = 320
        val h = 180
        val bg = 0xFF12161A.toInt()
        val feltColor = 0xFF128056.toInt()
        val white = 0xFFFFFFFF.toInt()
        val red = 0xFFFF0000.toInt()
        val pixels = IntArray(w * h) { bg }
        for (y in 20 until 160) {
            for (x in 20 until 300) {
                pixels[y * w + x] = feltColor
            }
        }
        // Draw white cue ball at (90, 90) radius 5 (proportional to 140px felt height)
        for (y in 85..95) {
            for (x in 85..95) {
                if ((x - 90) * (x - 90) + (y - 90) * (y - 90) <= 25) {
                    pixels[y * w + x] = white
                }
            }
        }
        // Draw red object ball at (210, 65) radius 5
        for (y in 60..70) {
            for (x in 205..215) {
                if ((x - 210) * (x - 210) + (y - 65) * (y - 65) <= 25) {
                    pixels[y * w + x] = red
                }
            }
        }

        val detector = TableDetector()
        val bounds = detector.detectFromPixels(pixels, w, h)
        assertNotNull("Expected table bounds to be detected", bounds)

        val tracker = BallTracker(table)
        val result = tracker.processPixels(pixels, w, h, bounds!!)
        assertTrue("Expected at least 2 balls detected", result.balls.size >= 2)
        assertTrue("Expected cue ball id=0", result.balls.any { it.id == 0 })
    }
}
