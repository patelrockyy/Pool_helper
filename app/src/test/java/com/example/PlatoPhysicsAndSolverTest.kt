package com.example

import com.example.calibration.CalibrationMaturity
import com.example.calibration.CalibrationRepository
import com.example.calibration.PhysicsFitter
import com.example.cushion.CushionEdge
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.HybridPhysicsEngine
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
    fun `table geometry matches vertical 1x2 Plato Pool proportions`() {
        assertEquals(1.0f, table.width, 0.001f)
        assertEquals(2.0f, table.height, 0.001f)
        assertEquals(6, table.pockets.size)
        assertTrue(table.pockets.any { it.id.name == "MIDDLE_LEFT" })
        assertTrue(table.pockets.any { it.id.name == "MIDDLE_RIGHT" })
    }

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
    fun `empirical cushion reproduces Plato angle loss and oblique sidespin coupling`() {
        val cushion = EmpiricalCushionResponse()
        // Replicate Shot 8 (15° into RIGHT rail, NoSpin) vs Shot 9 (15° into RIGHT rail, 100% Right Spin)
        val incoming15Deg = Vector2(2.4f, 0.64f)
        val noSpin = cushion.computeRebound(incoming15Deg, CushionEdge.RIGHT, SpinState.fromType(SpinType.SPIN_NONE), 0)
        val rightSpin = cushion.computeRebound(incoming15Deg, CushionEdge.RIGHT, SpinState.fromType(SpinType.SPIN_RIGHT), 0)

        // No-spin loses angle toward normal (outgoing angle < incoming 15°)
        val outAngleNoSpin = noSpin.outgoingAngleFromNormalDeg
        assertTrue("Expected NoSpin outgoing angle < 15° (was $outAngleNoSpin)", outAngleNoSpin < 14.5f)

        // 100% Right spin kicks steeply downward compared to NoSpin
        assertTrue(
            "Expected RightSpin outgoing y (${rightSpin.outgoingVelocity.y}) > NoSpin outgoing y (${noSpin.outgoingVelocity.y})",
            rightSpin.outgoingVelocity.y > noSpin.outgoingVelocity.y + 0.35f
        )

        // Replicate Shot 6 (0° perpendicular into TOP rail with 100% Left spin): ~0 lateral deflection
        val headOn = cushion.computeRebound(Vector2(0f, -2.5f), CushionEdge.TOP, SpinState.fromType(SpinType.SPIN_LEFT), 0)
        assertTrue("Expected near-zero lateral kick on 0° head-on hit", abs(headOn.outgoingVelocity.x) < 0.08f)
    }

    @Test
    fun `topspin follows forward and backspin draws backward after straight collision`() {
        val balls = listOf(
            BallState(0, Vector2(0.50f, 1.55f), group = BallGroup.CUE),
            BallState(9, Vector2(0.50f, 1.05f), group = BallGroup.TARGET)
        )
        val topSim = engine.simulateShot(balls, Vector2(0f, -1f), 0.36f, SpinType.SPIN_TOP)
        val backSim = engine.simulateShot(balls, Vector2(0f, -1f), 0.36f, SpinType.SPIN_BACK)

        val cueTopY = topSim.finalBalls.first { it.id == 0 }.position.y
        val cueBackY = backSim.finalBalls.first { it.id == 0 }.position.y
        assertTrue("Topspin ($cueTopY) should finish farther up-table than backspin ($cueBackY)", cueTopY < cueBackY - 0.15f)
    }

    @Test
    fun `normal shot solver pockets targets on vertical 1x2 Plato table`() {
        val balls = listOf(
            BallState(0, Vector2(0.45f, 1.45f), group = BallGroup.CUE),
            BallState(9, Vector2(0.76f, 0.42f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(balls, SolverConfig(objective = ShotObjective.NORMAL))
        assertTrue("Expected valid normal shot solution", candidates.isNotEmpty())
        val top = ranker.rank(candidates, balls, CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE).first()
        assertEquals(DetectedShotCategory.NORMAL, top.candidate.category)
        assertEquals(0, top.candidate.simulation.cushionsBeforeFirstHit)
        assertTrue(top.candidate.simulation.pocketEntries.any { it.ballId == 9 })
    }

    @Test
    fun `kickshot solver routes cue ball off at least one cushion when blocked`() {
        val balls = listOf(
            BallState(0, Vector2(0.35f, 1.50f), group = BallGroup.CUE),
            BallState(8, Vector2(0.55f, 1.06f), group = BallGroup.EIGHT),
            BallState(3, Vector2(0.70f, 1.02f), group = BallGroup.TARGET),
            BallState(9, Vector2(0.78f, 0.36f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(
            balls,
            SolverConfig(objective = ShotObjective.KICKSHOT, preferredTargetBallId = 9)
        )
        assertTrue("Expected valid kickshot solution", candidates.isNotEmpty())
        assertTrue(
            candidates.all {
                it.simulation.cushionsBeforeFirstHit >= 1 &&
                    it.simulation.firstBallHitId == 9 &&
                    !it.simulation.cueScratched
            }
        )
    }

    @Test
    fun `epic shot solver enforces at least 3 cushion contacts before hitting target`() {
        val balls = listOf(
            BallState(0, Vector2(0.28f, 1.52f), group = BallGroup.CUE),
            BallState(9, Vector2(0.78f, 0.35f), group = BallGroup.TARGET)
        )
        val candidates = solver.solve(
            balls,
            SolverConfig(objective = ShotObjective.EPIC_SHOT, preferredTargetBallId = 9)
        )
        assertTrue("Expected valid 3+ cushion Epic Shot solution", candidates.isNotEmpty())
        for (c in candidates) {
            assertTrue(
                "Epic shot must hit >= 3 cushions before target",
                c.simulation.cushionsBeforeFirstHit >= 3
            )
            assertEquals(9, c.simulation.firstBallHitId)
            assertFalse(c.simulation.cueScratched)
            assertTrue(c.simulation.pocketEntries.any { it.ballId == 9 })
        }
    }

    @Test
    fun `left spin running symmetry and check-run-check multi-bounce match V3 and V4`() {
        val cushion = EmpiricalCushionResponse()
        // V3_S1: 13.78° UP into RIGHT rail with 100% Left Spin (running side -> ~25° outgoing)
        val v3s1 = cushion.computeRebound(
            Vector2(3.10f, -0.76f),
            CushionEdge.RIGHT,
            SpinState.fromType(SpinType.SPIN_LEFT),
            0
        )
        assertTrue(
            "Expected V3_S1 running Left Spin outgoing ~22..29° (was ${v3s1.outgoingAngleFromNormalDeg}°)",
            v3s1.outgoingAngleFromNormalDeg in 21.5f..29.0f
        )

        // V4_S2: 17.71° DOWN into RIGHT rail with 100% Left Spin (check -> run -> check zigzag)
        val spin0 = SpinState.fromType(SpinType.SPIN_LEFT)
        val b0 = cushion.computeRebound(Vector2(3.2f, 1.02f), CushionEdge.RIGHT, spin0, 0)
        assertTrue(
            "Expected V4_S2 bounce 0 (check) to compress to ~4..11° (was ${b0.outgoingAngleFromNormalDeg}°)",
            b0.outgoingAngleFromNormalDeg in 3.5f..11.5f
        )
        val b1 = cushion.computeRebound(b0.outgoingVelocity, CushionEdge.LEFT, spin0.decayAfterCushion(), 1)
        assertTrue(
            "Expected V4_S2 bounce 1 (running) to widen above bounce 0 (b0=${b0.outgoingAngleFromNormalDeg}°, b1=${b1.outgoingAngleFromNormalDeg}°)",
            b1.outgoingAngleFromNormalDeg > b0.outgoingAngleFromNormalDeg + 3.0f
        )
    }

    @Test
    fun `calibration fitter validates 4-video Plato dataset on held-out shots`() {
        val fitter = PhysicsFitter()
        val emptyFit = fitter.fitAndValidate(emptyList())
        assertEquals(CalibrationMaturity.UNCALIBRATED_PRIOR, emptyFit.maturity)

        val videoObs = CalibrationRepository.platoVideoObservations()
        val fit = fitter.fitAndValidate(videoObs)
        assertEquals(11, fit.trainCount)
        assertEquals(5, fit.holdoutCount)
        assertNotNull(fit.meanAngleErrorDeg)
        assertTrue("Holdout angle MAE should be <= 4.0° (was ${fit.meanAngleErrorDeg})", (fit.meanAngleErrorDeg ?: 99f) <= 4.0f)
        assertEquals(CalibrationMaturity.VALIDATED_OUT_OF_SAMPLE, fit.maturity)
    }

    @Test
    fun `vision detector locates vertical 1x2 felt table and cue plus object ball`() {
        val w = 180
        val h = 320
        val bg = 0xFF12161A.toInt()
        val feltColor = 0xFF128056.toInt()
        val white = 0xFFFFFFFF.toInt()
        val red = 0xFFFF0000.toInt()
        val pixels = IntArray(w * h) { bg }
        // 1:2 portrait felt rectangle: width=100 (x:40..140), height=200 (y:60..260)
        for (y in 60 until 260) {
            for (x in 40 until 140) {
                pixels[y * w + x] = feltColor
            }
        }
        // White cue ball at (90, 180) radius 4
        for (y in 176..184) {
            for (x in 86..94) {
                if ((x - 90) * (x - 90) + (y - 180) * (y - 180) <= 16) {
                    pixels[y * w + x] = white
                }
            }
        }
        // Red object ball at (115, 110) radius 4
        for (y in 106..114) {
            for (x in 111..119) {
                if ((x - 115) * (x - 115) + (y - 110) * (y - 110) <= 16) {
                    pixels[y * w + x] = red
                }
            }
        }

        val detector = TableDetector()
        val bounds = detector.detectFromPixels(pixels, w, h)
        assertNotNull("Expected vertical table bounds to be detected", bounds)

        val tracker = BallTracker(table)
        val result = tracker.processPixels(pixels, w, h, bounds!!)
        assertTrue("Expected at least 2 balls detected (got ${result.balls.size})", result.balls.size >= 2)
        assertTrue("Expected cue ball id=0", result.balls.any { it.id == 0 })
    }
}
