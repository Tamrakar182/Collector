package com.tamrakar.collector.imaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportFrameTest {
    @Test fun ownProportionsKeepTheSize() = assertEquals(ExportFrame(1200, 900), ExportFrame.around(1200, 900, 1200 / 900.0))

    @Test fun framesHoldTheWholePiece() {
        assertEquals(ExportFrame(1200, 1200), ExportFrame.around(1200, 900, 1.0))
        assertEquals(ExportFrame(1200, 1500), ExportFrame.around(1200, 900, .8))
        assertEquals(ExportFrame(1600, 900), ExportFrame.around(600, 900, 16 / 9.0))
    }

    @Test fun hugePiecesAreReducedInProportion() {
        assertEquals(ExportFrame(4096, 3072), ExportFrame.around(8000, 6000, 8000 / 6000.0))
        assertEquals(ExportFrame(4096, 4096), ExportFrame.around(8000, 6000, 1.0))
    }

    @Test fun pieceFillsAMatchingFrameExactly() {
        assertEquals(Box(0, 0, 1000, 750), ExportFrame(1000, 750).place(4000, 3000, 0f))
        // Rounded proportions must not leave an empty line.
        val frame = ExportFrame.around(4031, 3023, 4031 / 3023.0)
        assertEquals(Box(0, 0, frame.width, frame.height), frame.place(4031, 3023, 0f))
    }

    @Test fun marginIsKeptAndPieceIsCentred() {
        assertEquals(Box(100, 300, 900, 700), ExportFrame(1000, 1000).place(200, 100, .1f))
    }

    @Test fun limits() {
        assertTrue(ExportFrame(16, 4096).isValid)
        assertFalse(ExportFrame(15, 100).isValid)
        assertFalse(ExportFrame(100, 4097).isValid)
        assertEquals(Box(0, 7, 16, 8), ExportFrame(16, 16).place(4000, 10, 0f))
    }
}
