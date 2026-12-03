package com.privatevault.app.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WalletStackGeometryTest {
    private val epsilon = .001f

    // A 360 dp phone at density 1: the cell is 328 wide, a face 207 tall.
    private val width = 328f
    private val face = 207f

    private fun layout(
        count: Int,
        fraction: Float,
        columns: Int = 1,
        width: Float = this.width,
        cell: Float = walletCellWidth(width, columns, 16f, 420f),
        captions: FloatArray = FloatArray(count) { 28f },
        extras: FloatArray = FloatArray(count),
        fractions: FloatArray = FloatArray(count) { fraction },
        band: Float = 52f,
    ) = WalletStackLayout(width, cell, columns, 16f, 20f, band, FloatArray(count) { cell / 1.586f }, captions, extras,
        fractions)

    @Test fun bandIsTheLargestOfMinimumQuarterAndTitle() {
        assertEquals(52f, stackBand(face, 51f, 52f), epsilon)
        // A wide card shows a quarter of itself.
        assertEquals(100f, stackBand(400f, 51f, 52f), epsilon)
        // The largest font grows the band so the title line still fits.
        assertEquals(75f, stackBand(face, 75f, 52f), epsilon)
        // Always at least a 48 dp touch target.
        assertTrue(STACK_BAND_MIN_DP >= 48f)
    }

    @Test fun cardsBehindNarrowALittleNeverBelowNinetyFivePercent() {
        assertEquals(1f, stackScale(2, 3), epsilon)
        assertEquals(.988f, stackScale(1, 3), epsilon)
        assertEquals(.976f, stackScale(0, 3), epsilon)
        assertEquals(.95f, stackScale(0, 10), epsilon)
        assertEquals(1f, stackScale(0, 1), epsilon)
    }

    @Test fun staggerIsTwentyFourMillisecondsCappedAtOneHundredSixty() {
        assertEquals(0L, staggerStepMillis(1))
        assertEquals(24L, staggerStepMillis(2))
        assertEquals(24L, staggerStepMillis(7))
        assertEquals(22L, staggerStepMillis(8))
        for (count in 1..40) {
            val delays = (0 until count).map { staggerDelayMillis(it, count, spreading = true) }
            assertTrue("count $count", delays.max() <= STACK_STAGGER_CAP_MS)
        }
    }

    @Test fun spreadingLeadsWithTheFrontCardAndGatheringWithTheBackCard() {
        assertEquals(listOf(48L, 24L, 0L), (0 until 3).map { staggerDelayMillis(it, 3, spreading = true) })
        assertEquals(listOf(0L, 24L, 48L), (0 until 3).map { staggerDelayMillis(it, 3, spreading = false) })
        assertEquals(0L, staggerDelayMillis(0, 1, spreading = true))
    }

    @Test fun fadesRunOverTheFirstAndLastFortyPercent() {
        assertEquals(0f, spreadOnlyAlpha(0f), epsilon)
        assertEquals(0f, spreadOnlyAlpha(.6f), epsilon)
        assertEquals(.5f, spreadOnlyAlpha(.8f), epsilon)
        assertEquals(1f, spreadOnlyAlpha(1f), epsilon)
        assertEquals(1f, stackOnlyAlpha(0f), epsilon)
        assertEquals(.5f, stackOnlyAlpha(.2f), epsilon)
        assertEquals(0f, stackOnlyAlpha(.4f), epsilon)
        assertEquals(0f, stackOnlyAlpha(1f), epsilon)
        // The band label is gone before the kind word starts to come back, so the two never overlap.
        for (step in 0..100) {
            val at = step / 100f
            assertTrue(stackOnlyAlpha(at) == 0f || spreadOnlyAlpha(at) == 0f)
        }
        assertEquals(.5f, spreadRoom(.3f), epsilon)
        assertEquals(1f, spreadRoom(.6f), epsilon)
    }

    @Test fun bandShowsOnlyTheLastFourDigits() {
        assertEquals("•• 4242", bandDigits("4111 1111 1111 4242"))
        assertEquals("•• 0005", bandDigits("3782-822463-10005"))
        assertEquals("•• 12", bandDigits("12"))
        assertEquals("", bandDigits(""))
        assertEquals("", bandDigits("not set"))
    }

    @Test fun cellWidthMatchesTheGallery() {
        assertEquals(328f, walletCellWidth(328f, 1, 16f, 420f), epsilon)
        assertEquals(420f, walletCellWidth(768f, 1, 16f, 420f), epsilon)
        assertEquals(376f, walletCellWidth(768f, 2, 16f, 420f), epsilon)
        assertEquals(370f, walletCellWidth(1142f, 3, 16f, 420f), epsilon)
    }

    @Test fun stackedCardsSitOneBandApartWithTheFrontCardWhole() {
        val stack = layout(4, 0f)
        val cell = width / 1.586f
        for (i in 0 until 4) {
            assertEquals(i * 52f, stack.y(i), epsilon)
            assertEquals(0f, stack.x(i), epsilon)
            assertEquals(stackScale(i, 4), stack.scale(i), epsilon)
        }
        assertEquals(3 * 52f + cell + 28f + 20f, stack.height(), epsilon)
        assertEquals(stack.stackHeight, stack.height(), epsilon)
        // Only the front card's caption shows; nothing that belongs to the spread layout does.
        assertEquals(1f, stack.captionAlpha(3), epsilon)
        for (i in 0 until 3) assertEquals(0f, stack.captionAlpha(i), epsilon)
        for (i in 0 until 4) assertEquals(0f, stack.extraAlpha(i), epsilon)
    }

    @Test fun spreadCardsSitInTodaysColumn() {
        val captions = floatArrayOf(28f, 0f, 40f)
        val stack = layout(3, 1f, captions = captions)
        val cell = width / 1.586f
        assertEquals(0f, stack.y(0), epsilon)
        assertEquals(cell + 28f + 20f, stack.y(1), epsilon)
        assertEquals(cell + 28f + 20f + cell + 20f, stack.y(2), epsilon)
        assertEquals(3 * cell + 68f + 60f, stack.height(), epsilon)
        assertEquals(stack.spreadHeight, stack.height(), epsilon)
        for (i in 0 until 3) {
            assertEquals(1f, stack.scale(i), epsilon)
            assertEquals(1f, stack.captionAlpha(i), epsilon)
            assertEquals(stack.y(i) + cell, stack.captionTop(i), epsilon)
        }
    }

    @Test fun aSingleColumnStaysCentred() {
        val stack = layout(2, .5f, width = 768f)
        assertEquals((768f - 420f) / 2, stack.x(0), epsilon)
        assertEquals((768f - 420f) / 2, stack.x(1), epsilon)
    }

    @Test fun onWideScreensTheStackDealsOutIntoTheGrid() {
        val wide = 1142f
        val cell = walletCellWidth(wide, 3, 16f, 420f)
        val stacked = layout(5, 0f, columns = 3, width = wide)
        for (i in 0 until 5) assertEquals((wide - cell) / 2, stacked.x(i), epsilon)
        val spread = layout(5, 1f, columns = 3, width = wide)
        val faceHeight = cell / 1.586f
        val rowStep = faceHeight + 28f + 20f
        val expected = listOf(0f to 0f, cell + 16f to 0f, 2 * (cell + 16f) to 0f, 0f to rowStep, cell + 16f to rowStep)
        expected.forEachIndexed { i, (x, y) ->
            assertEquals(x, spread.x(i), epsilon)
            assertEquals(y, spread.y(i), epsilon)
        }
        assertEquals(2 * rowStep, spread.height(), epsilon)
    }

    @Test fun rowsAreAsTallAsTheirTallestCell() {
        val spread = layout(3, 1f, columns = 2, width = 768f, captions = floatArrayOf(0f, 40f, 0f))
        val faceHeight = walletCellWidth(768f, 2, 16f, 420f) / 1.586f
        assertEquals(faceHeight + 40f + 20f, spread.y(2), epsilon)
    }

    @Test fun handOffsOfTheFrontExpiredCardShowOnlyWhenSpread() {
        val extras = floatArrayOf(150f, 150f)
        val captions = floatArrayOf(28f, 28f)
        val stacked = layout(2, 0f, captions = captions, extras = extras)
        val cell = width / 1.586f
        assertEquals(52f + cell + 28f + 20f, stacked.height(), epsilon)
        assertEquals(0f, stacked.extraAlpha(1), epsilon)
        val spread = layout(2, 1f, captions = captions, extras = extras)
        assertEquals(2 * (cell + 28f + 150f + 20f), spread.height(), epsilon)
        assertEquals(1f, spread.extraAlpha(1), epsilon)
        assertEquals(spread.y(1) + cell + 28f, spread.extraTop(1), epsilon)
    }

    @Test fun cardsNeverPassEachOtherWhileTheFrontLeads() {
        // The stagger keeps each card at least as far along as the one behind it, in both directions.
        val random = Random(7)
        repeat(500) {
            val count = random.nextInt(2, 9)
            val fractions = FloatArray(count) { random.nextFloat() }.apply { sort() }
            val captions = FloatArray(count) { if (random.nextBoolean()) 28f else 0f }
            val stack = layout(count, 0f, captions = captions, fractions = fractions)
            for (i in 0 until count - 1) {
                assertTrue("count $count card $i", stack.y(i + 1) - stack.y(i) >= stack.band - epsilon)
            }
        }
    }

    @Test fun heightIsContinuousAndHoldsEveryFace() {
        val captions = floatArrayOf(28f, 0f, 28f, 40f)
        val extras = floatArrayOf(0f, 150f, 0f, 150f)
        var previous = layout(4, 0f, captions = captions, extras = extras).height()
        for (step in 1..200) {
            val at = step / 200f
            val fractions = FloatArray(4) { (at * 1.3f - (3 - it) * .1f).coerceIn(0f, 1f) }
            val stack = layout(4, 0f, captions = captions, extras = extras, fractions = fractions)
            val height = stack.height()
            assertTrue("step $step", kotlin.math.abs(height - previous) < 40f)
            for (i in 0 until 4) assertTrue("step $step card $i", height >= stack.y(i) + stack.scale(i) * width / 1.586f)
            previous = height
        }
    }

    @Test fun emptyAndSingleGroups() {
        val empty = layout(0, 0f)
        assertEquals(0f, empty.height(), epsilon)
        // One card looks the same either way: it is whole, at the top, with its caption.
        val one = layout(1, 0f)
        assertEquals(0f, one.y(0), epsilon)
        assertEquals(1f, one.scale(0), epsilon)
        assertEquals(1f, one.captionAlpha(0), epsilon)
        assertEquals(layout(1, 1f).height(), one.height(), epsilon)
    }

    @Test fun fractionsOutsideTheRangeAreClamped() {
        val stack = layout(2, 0f, fractions = floatArrayOf(-.2f, 1.3f))
        assertEquals(0f, stack.fraction(0), epsilon)
        assertEquals(1f, stack.fraction(1), epsilon)
    }
}
