package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoleTrackerTest {

    @Test fun `a recurring character enters with their own voice and rehearsal does not count as speech`() {
        val tracker = RoleTracker(2)
        val scene = "小明轻声说：“来吧。”\n小红问道：“哪里？”\n小明说：“这里。”"
        tracker.prepareScene(scene, 0)
        assertEquals(0, tracker.badges.single().lineCount)
        assertEquals("R0", tracker.roleFor("小明", 3))
        assertEquals(1, tracker.badges.single().lineCount)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小红", 3))
    }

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

    // --- Short-line recurring promotion -----------------------------------

    @Test fun `short recurring speaker is promoted on the second line`() {
        val tracker = RoleTracker(maxRoles = 2)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小明", 5))
        assertEquals("R0", tracker.roleFor("小明", 5))
        assertEquals("R0", tracker.roleFor("小明", 3))
        assertEquals(1, tracker.roleCount)
    }

    @Test fun `earlier short lines count toward the badge line count`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("小明", 5)
        tracker.roleFor("小明", 5)
        tracker.roleFor("小明", 5)
        assertEquals(RoleBadge("R0", "小明", Gender.UNKNOWN, 3), tracker.badges.single())
    }

    @Test fun `blank lines do not count toward line promotion`() {
        val tracker = RoleTracker(maxRoles = 2)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小明", 0))
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小明", 0))
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("小明", 5))
        assertEquals(0, tracker.roleCount)
        assertEquals("R0", tracker.roleFor("小明", 5))
    }

    @Test fun `short-line promotion keeps roles stable and respects the cap`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("小明", 4)
        tracker.roleFor("小红", 4)
        assertEquals("R0", tracker.roleFor("小明", 4))
        assertEquals("R1", tracker.roleFor("小红", 4))
        // Cap reached: a third recurring short-line speaker stays on narrator.
        tracker.roleFor("老王", 4)
        assertEquals(RoleTracker.NARRATOR, tracker.roleFor("老王", 4))
        assertEquals(2, tracker.roleCount)
        // Promoted speakers keep their keys.
        assertEquals("R0", tracker.roleFor("小明", 4))
        assertEquals("R1", tracker.roleFor("小红", 4))
    }

    // --- Gender inference -------------------------------------------------

    @Test fun `unknown gender without any context signal`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("阿离", RoleTracker.promoteThreshold, "")
        assertEquals(Gender.UNKNOWN, tracker.genderOf("阿离"))
        assertEquals(Gender.UNKNOWN, tracker.genderOf(null))
        assertEquals(Gender.UNKNOWN, tracker.genderOf("从未出现过的人"))
    }

    @Test fun `female appellations infer female gender`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("林晚", RoleTracker.promoteThreshold, "林晚是个漂亮的姑娘，她转过身来")
        assertEquals(Gender.FEMALE, tracker.genderOf("林晚"))
    }

    @Test fun `male appellations infer male gender`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("张三", RoleTracker.promoteThreshold, "张三是个少年，他推开门走了进去")
        assertEquals(Gender.MALE, tracker.genderOf("张三"))
    }

    @Test fun `她 outweighs the generic 他 on an equal mention count`() {
        val tracker = RoleTracker(maxRoles = 2)
        // One mention of each pronoun — 她 (weight 2) must still win over 他
        // (weight 1, since 他 doubles as Chinese's generic/unknown pronoun).
        tracker.roleFor("小雨", RoleTracker.promoteThreshold, "他和她一起走了")
        assertEquals(Gender.FEMALE, tracker.genderOf("小雨"))
    }

    @Test fun `gender votes accumulate across multiple lines`() {
        val tracker = RoleTracker(maxRoles = 2)
        // A line with no gendered signal at all leaves it undecided...
        tracker.roleFor("苏晴", 10, "苏晴抬起头看向门口")
        assertEquals(Gender.UNKNOWN, tracker.genderOf("苏晴"))
        // ...but the running tally (not just the latest line) decides it once
        // real signal shows up, without forgetting earlier calls happened.
        tracker.roleFor("苏晴", RoleTracker.promoteThreshold, "苏晴是个温柔的女子，她低下头")
        assertEquals(Gender.FEMALE, tracker.genderOf("苏晴"))
    }

    // --- Badges -------------------------------------------------------

    @Test fun `badges expose promoted speakers ordered by role key`() {
        val tracker = RoleTracker(maxRoles = 2)
        val threshold = RoleTracker.promoteThreshold
        tracker.roleFor("小明", threshold, "小明是个少年，他喊道")
        tracker.roleFor("小红", threshold, "小红是个姑娘，她笑着说")
        tracker.roleFor("小明", 20, "小明又说")

        val badges = tracker.badges
        assertEquals(2, badges.size)
        assertEquals(RoleBadge("R0", "小明", Gender.MALE, 2), badges[0])
        assertEquals(RoleBadge("R1", "小红", Gender.FEMALE, 1), badges[1])
    }

    @Test fun `badges are empty until someone is promoted`() {
        val tracker = RoleTracker(maxRoles = 2)
        tracker.roleFor("路人甲", 30, "路人甲摆摆手")
        assertTrue(tracker.badges.isEmpty())
    }

    // --- Snapshot / restore ---------------------------------------------

    @Test fun `snapshot and restore round-trip speaker to role assignments`() {
        val tracker = RoleTracker(maxRoles = 4)
        val threshold = RoleTracker.promoteThreshold
        tracker.roleFor("小明", threshold)
        tracker.roleFor("小红", threshold)

        val snapshot = tracker.snapshot()
        assertEquals(mapOf("小明" to "R0", "小红" to "R1"), snapshot)

        val restored = RoleTracker(maxRoles = 4)
        restored.restore(snapshot)
        // Restored speakers keep their original voice, no re-promotion needed.
        assertEquals("R0", restored.roleFor("小明", 5))
        assertEquals("R1", restored.roleFor("小红", 5))
        // freeSlot is advanced past the highest restored index.
        assertEquals("R2", restored.roleFor("老王", threshold))
        assertEquals(3, restored.roleCount)
    }

    @Test fun `restore on a fresh tracker starts free slot after the gap`() {
        val restored = RoleTracker(maxRoles = 4)
        restored.restore(mapOf("小明" to "R0", "小红" to "R2"))
        assertEquals("R3", restored.roleFor("新人", RoleTracker.promoteThreshold))
    }
}
