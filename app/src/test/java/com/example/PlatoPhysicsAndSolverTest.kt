package com.example

import com.example.cushion.CushionEdge
import com.example.cushion.EmpiricalCushionResponse
import com.example.physics.BallGroup
import com.example.physics.BallState
import com.example.physics.HybridPhysicsEngine
import com.example.physics.PocketId
import com.example.physics.TableGeometry
import com.example.physics.Vector2
import com.example.solver.GameMode
import com.example.solver.SimpleShotSolver
import com.example.solver.SimpleShotType
import com.example.solver.SimpleSolveResult
import com.example.spin.SpinState
import com.example.spin.SpinType
import com.example.vision.BallTracker
import com.example.vision.TableDetector
import com.example.vision.TableScreenBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlatoPhysicsAndSolverTest {

    private val table = TableGeometry()
    private val engine = HybridPhysicsEngine(table)
    private val solver = SimpleShotSolver(table)

    @Test
    fun `table geometry matches vertical 1x2 Plato Pool proportions`() {
        assertEquals(1.0f, table.width, 0.001f)
        assertEquals(2.0f, table.height, 0.001f)
        assertEquals(6, table.pockets.size)
        assertTrue(table.pockets.any { it.id == PocketId.MIDDLE_LEFT && it.id.shortCode == "ML" })
        assertTrue(table.pockets.any { it.id == PocketId.MIDDLE_RIGHT && it.id.shortCode == "MR" })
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
    fun `scaleToScreen scales half-resolution CV bounds 1 to 1 onto full display`() {
        val cvBounds = TableScreenBounds(
            leftPx = 114f,
            topPx = 208f,
            rightPx = 364f,
            bottomPx = 702f,
            confidence = 0.92f,
            frameWidth = 480,
            frameHeight = 854
        )
        val scaled = cvBounds.scaleToScreen(screenWidth = 960, screenHeight = 1708)
        assertEquals(228f, scaled.leftPx, 0.01f)
        assertEquals(416f, scaled.topPx, 0.01f)
        assertEquals(728f, scaled.rightPx, 0.01f)
        assertEquals(1404f, scaled.bottomPx, 0.01f)
        assertEquals(960, scaled.frameWidth)
        assertEquals(1708, scaled.frameHeight)
    }

    @Test
    fun `empirical cushion reproduces Plato angle loss and oblique sidespin coupling`() {
        val cushion = EmpiricalCushionResponse()
        val incoming15Deg = Vector2(2.4f, 0.64f)
        val noSpin = cushion.computeRebound(incoming15Deg, CushionEdge.RIGHT, SpinState.fromType(SpinType.SPIN_NONE), 0)
        val rightSpin = cushion.computeRebound(incoming15Deg, CushionEdge.RIGHT, SpinState.fromType(SpinType.SPIN_RIGHT), 0)

        val outAngleNoSpin = noSpin.outgoingAngleFromNormalDeg
        assertTrue("Expected NoSpin outgoing angle < 15° (was $outAngleNoSpin)", outAngleNoSpin < 14.5f)
        assertTrue(
            "Expected RightSpin outgoing y (${rightSpin.outgoingVelocity.y}) > NoSpin outgoing y (${noSpin.outgoingVelocity.y})",
            rightSpin.outgoingVelocity.y > noSpin.outgoingVelocity.y + 0.35f
        )

        val headOn = cushion.computeRebound(Vector2(0f, -2.5f), CushionEdge.TOP, SpinState.fromType(SpinType.SPIN_LEFT), 0)
        assertTrue("Expected near-zero lateral kick on 0° head-on hit", abs(headOn.outgoingVelocity.x) < 0.08f)
    }

    @Test
    fun `left spin running symmetry and check-run-check multi-bounce match V3 and V4`() {
        val cushion = EmpiricalCushionResponse()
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
    fun `simple solver solves Normal, Kickshot, and Bank Shot quickly`() {
        val balls = listOf(
            BallState(0, Vector2(0.45f, 1.45f), group = BallGroup.CUE),
            BallState(9, Vector2(0.76f, 0.42f), group = BallGroup.SOLID)
        )

        val normal = solver.solve(balls, 9, PocketId.TOP_RIGHT, SimpleShotType.NORMAL, SpinType.SPIN_NONE)
        assertTrue("Expected normal shot Success", normal is SimpleSolveResult.Success)
        val nSol = (normal as SimpleSolveResult.Success).solution
        assertEquals(PocketId.TOP_RIGHT, nSol.activePocket)
        assertFalse(nSol.switchedFromRequestedPocket)
        assertEquals(2, nSol.cuePath.size)
        assertEquals(2, nSol.targetPath.size)
        assertTrue("Expected fast solve < 25ms (was ${nSol.solveTimeUs}us)", nSol.solveTimeUs < 25_000L)

        // Blocked direct shot -> Kickshot off rail
        val kickBalls = listOf(
            BallState(0, Vector2(0.28f, 1.48f), group = BallGroup.CUE),
            BallState(5, Vector2(0.52f, 0.96f), group = BallGroup.SOLID),
            BallState(9, Vector2(0.78f, 0.38f), group = BallGroup.STRIPE)
        )
        val kick = solver.solve(kickBalls, 9, PocketId.TOP_RIGHT, SimpleShotType.KICKSHOT, SpinType.SPIN_NONE)
        assertTrue("Expected kickshot Success", kick is SimpleSolveResult.Success)
        val kSol = (kick as SimpleSolveResult.Success).solution
        assertNotNull(kSol.cushionHitPoint)
        assertEquals(3, kSol.cuePath.size)

        // Bank shot -> target ball bounces off rail into opposite pocket
        val bankBalls = listOf(
            BallState(0, Vector2(0.52f, 1.50f), group = BallGroup.CUE),
            BallState(4, Vector2(0.74f, 0.90f), group = BallGroup.SOLID)
        )
        val bank = solver.solve(bankBalls, 4, PocketId.TOP_LEFT, SimpleShotType.BANK, SpinType.SPIN_NONE)
        assertTrue("Expected bank shot Success", bank is SimpleSolveResult.Success)
        val bSol = (bank as SimpleSolveResult.Success).solution
        assertNotNull(bSol.cushionHitPoint)
        assertEquals(3, bSol.targetPath.size)
    }

    @Test
    fun `simple solver falls back to alternate pocket when requested pocket is blocked`() {
        val balls = listOf(
            BallState(0, Vector2(0.50f, 1.45f), group = BallGroup.CUE),
            BallState(1, Vector2(0.50f, 0.60f), group = BallGroup.SOLID),
            // Blocker sitting right on the path from ball 1 to TOP_RIGHT pocket
            BallState(2, Vector2(0.75f, 0.30f), group = BallGroup.SOLID)
        )
        val result = solver.solve(balls, 1, PocketId.TOP_RIGHT, SimpleShotType.NORMAL, SpinType.SPIN_NONE)
        assertTrue("Expected fallback pocket Success (got $result)", result is SimpleSolveResult.Success)
        val sol = (result as SimpleSolveResult.Success).solution
        assertTrue("Expected switchedFromRequestedPocket = true", sol.switchedFromRequestedPocket)
        assertTrue("Expected alternate pocket != TOP_RIGHT", sol.activePocket != PocketId.TOP_RIGHT)
    }

    @Test
    fun `simple solver returns Impossible when all 6 pockets are blocked`() {
        val targetPos = Vector2(0.50f, 1.00f)
        // Surround target ball closely on all 6 pocket rays so no normal/clean line escapes
        val blockers = PocketId.entries.mapIndexed { idx, pid ->
            val dir = (table.pocketById(pid).center - targetPos).normalized()
            BallState(idx + 2, targetPos + dir * 0.14f, group = BallGroup.SOLID)
        }
        val balls = listOf(
            BallState(0, Vector2(0.50f, 1.72f), group = BallGroup.CUE),
            BallState(1, targetPos, group = BallGroup.SOLID)
        ) + blockers

        val result = solver.solve(balls, 1, PocketId.TOP_LEFT, SimpleShotType.NORMAL, SpinType.SPIN_NONE)
        assertTrue("Expected Impossible when all 6 pockets are blocked (got $result)", result is SimpleSolveResult.Impossible)
    }

    @Test
    fun `vision detector locates vertical 1x2 table and separates 8-ball and 9-ball modes`() {
        val w = 180
        val h = 320
        val bg = 0xFF12161A.toInt()
        val feltColor = 0xFF128056.toInt()
        val white = 0xFFFFFFFF.toInt()
        val red = 0xFFE53935.toInt()
        val black = 0xFF111214.toInt()
        val pixels = IntArray(w * h) { bg }

        for (y in 60 until 260) {
            for (x in 40 until 140) {
                pixels[y * w + x] = feltColor
            }
        }

        fun drawBall(cx: Int, cy: Int, color: Int, r: Int = 4) {
            for (y in (cy - r)..(cy + r)) {
                for (x in (cx - r)..(cx + r)) {
                    if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) {
                        pixels[y * w + x] = color
                    }
                }
            }
        }

        drawBall(90, 195, white)
        drawBall(115, 115, red)
        drawBall(65, 130, black)

        val detector = TableDetector()
        val bounds = detector.detectFromPixels(pixels, w, h)
        assertNotNull("Expected vertical table bounds to be detected", bounds)

        val tracker = BallTracker(table)
        val res8 = tracker.processPixels(pixels, w, h, bounds!!, GameMode.EIGHT_BALL)
        assertTrue("Expected >= 3 balls in 8-ball mode (got ${res8.detectedInfo.size})", res8.detectedInfo.size >= 3)
        assertTrue("Expected cue ball id=0", res8.detectedInfo.any { it.id == 0 && it.group == BallGroup.CUE })
        assertTrue("Expected 8-ball separated", res8.detectedInfo.any { it.id == 8 && it.group == BallGroup.EIGHT })

        tracker.reset()
        val res9 = tracker.processPixels(pixels, w, h, bounds, GameMode.NINE_BALL)
        assertTrue("Expected cue ball in 9-ball mode", res9.detectedInfo.any { it.id == 0 })
        assertTrue("Expected red ball mapped to 3 in 9-ball mode", res9.detectedInfo.any { it.id == 3 })
    }
}
