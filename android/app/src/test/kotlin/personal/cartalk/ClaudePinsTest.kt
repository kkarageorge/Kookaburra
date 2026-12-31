package personal.cartalk

import org.junit.Assert.assertEquals
import org.junit.Test
import personal.cartalk.core.Project

class ClaudePinsTest {
    private val garden = Project("chan_Garden1", "Garden")
    private val boat = Project("chan_Boat1", "Boat plans")

    @Test fun `the list goes before pins he added himself`() =
        assertEquals(listOf(garden, boat), ClaudePins.merge(listOf(boat), listOf(garden)))

    @Test fun `a pin that is already there isn't added twice and gets the new name`() =
        assertEquals(listOf(Project(boat.id, "Boat"), garden), ClaudePins.merge(listOf(boat, garden), listOf(Project(boat.id, "Boat"))))

    @Test fun `the same project sent twice is pinned once`() =
        assertEquals(listOf(garden), ClaudePins.merge(emptyList(), listOf(garden, garden)))
}
