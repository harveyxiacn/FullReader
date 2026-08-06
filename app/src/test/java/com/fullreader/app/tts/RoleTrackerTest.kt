package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class RoleTrackerTest {

    @Test fun `null speaker stays on narrator`() {
        val tracker = RoleTracker(maxRoles = 2)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor(null, 100))
    }

    @Test fun `one-off speaker never gets a role`() {
        val tracker = RoleTracker(maxRoles = 2)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("路人甲", 30))
        assertEquals(0, tracker.roleCount)
    }

    @Test fun `recurring speaker is promoted after threshold`() {
        val tracker = RoleTracker(maxRoles = 2)
        val threshold = RoleTracker.promoteThreshold
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小明", threshold - 1))
        assertEquals("R0", tracker.roleFor("小明", threshold))
        assertEquals("R0", tracker.roleFor("小明", 10))
        assertEquals(1, tracker.roleCount)
    }

    @Test fun `distinct leads get distinct roles`() {
        val tracker = RoleTracker(maxRoles = 4)
        val threshold = RoleTracker.promoteThreshold
        assertEquals("R0", tracker.roleFor("小明", threshold))
        assertEquals("R1", tracker.roleFor("小红", threshold))
        assertEquals("R2", tracker.roleFor("老王", threshold))
        assertEquals(3, tracker.roleCount)
    }

    @Test fun `max roles cap keeps extras on narrator`() {
        val tracker = RoleTracker(maxRoles = 2)
        val threshold = RoleTracker.promoteThreshold
        assertEquals("R0", tracker.roleFor("小明", threshold))
        assertEquals("R1", tracker.roleFor("小红", threshold))
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("老王", threshold))
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("老赵", threshold))
        assertEquals(2, tracker.roleCount)
    }
}
