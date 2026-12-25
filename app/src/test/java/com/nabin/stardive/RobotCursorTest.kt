package com.nabin.stardive

import com.nabin.stardive.shared.CompanionLogic
import com.nabin.stardive.shared.CompanionPose
import com.nabin.stardive.shared.CursorPhase
import com.nabin.stardive.shared.CursorSize
import com.nabin.stardive.shared.CursorStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.3.1 companion cursor styles + pose mapping. */
class RobotCursorTest {

    @Test fun styleFromId() {
        assertEquals(CursorStyle.ROBOT, CursorStyle.fromId("robot"))
        assertEquals(CursorStyle.WEB_HERO, CursorStyle.fromId("web_hero"))
        assertEquals(CursorStyle.HOODED_MONARCH, CursorStyle.fromId("hooded_monarch"))
        assertEquals(CursorStyle.TEARDROP, CursorStyle.fromId("teardrop"))
        assertEquals(CursorStyle.DOT, CursorStyle.fromId("dot"))
        assertEquals(CursorStyle.ROBOT, CursorStyle.fromId(null))
        assertEquals(CursorStyle.ROBOT, CursorStyle.fromId("iron-man"))
        assertEquals(
            listOf("Robot", "Web Hero", "Hooded Monarch", "Teardrop", "Dot"),
            CursorStyle.entries.map { it.label }
        )
    }

    @Test fun companionVisibility() {
        assertTrue(CompanionLogic.showsCompanionWhenIdle(CursorStyle.ROBOT))
        assertTrue(CompanionLogic.showsCompanionWhenIdle(CursorStyle.WEB_HERO))
        assertTrue(CompanionLogic.showsCompanionWhenIdle(CursorStyle.HOODED_MONARCH))
        assertFalse(CompanionLogic.showsCompanionWhenIdle(CursorStyle.TEARDROP))
        assertFalse(CompanionLogic.showsCompanionWhenIdle(CursorStyle.DOT))
    }

    @Test fun poseMapping() {
        assertEquals(CompanionPose.IDLE,
            CompanionLogic.poseFor(CursorPhase.HIDDEN))
        assertEquals(CompanionPose.LISTENING,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, listening = true))
        assertEquals(CompanionPose.THINKING,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, running = true, thinking = true))
        assertEquals(CompanionPose.WORKING,
            CompanionLogic.poseFor(CursorPhase.CLICK, running = true))
        assertEquals(CompanionPose.WORKING,
            CompanionLogic.poseFor(CursorPhase.MOVING, running = true))
        assertEquals(CompanionPose.WORKING,
            CompanionLogic.poseFor(CursorPhase.POINT))
        assertEquals(CompanionPose.WORKING,
            CompanionLogic.poseFor(CursorPhase.LONG_PRESS, running = true))
        assertEquals(CompanionPose.SCROLLING,
            CompanionLogic.poseFor(CursorPhase.SWIPE, running = true))
        assertEquals(CompanionPose.TYPING,
            CompanionLogic.poseFor(CursorPhase.TYPING, running = true))
        assertEquals(CompanionPose.PAUSED,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, paused = true))
        assertEquals(CompanionPose.ERROR,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, hasError = true))
        assertEquals(CompanionPose.DONE,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, done = true))
        assertEquals(CompanionPose.CONFIRM,
            CompanionLogic.poseFor(CursorPhase.CLICK, countdown = 3, running = true))
    }

    @Test fun stickerPackMapping() {
        assertEquals("robot", CompanionLogic.stickerAssetDir(CursorStyle.ROBOT))
        assertEquals("webhero", CompanionLogic.stickerAssetDir(CursorStyle.WEB_HERO))
        assertEquals("monarch", CompanionLogic.stickerAssetDir(CursorStyle.HOODED_MONARCH))
        assertEquals(null, CompanionLogic.stickerAssetDir(CursorStyle.TEARDROP))
        assertEquals(null, CompanionLogic.stickerAssetDir(CursorStyle.DOT))
        assertEquals(0, CompanionLogic.stickerPoseIndex(CompanionPose.WORKING))
        assertEquals(6, CompanionLogic.stickerPoseIndex(CompanionPose.SCROLLING))
        assertEquals(1, CompanionLogic.stickerPoseIndex(CompanionPose.TYPING))
        assertEquals(2, CompanionLogic.stickerPoseIndex(CompanionPose.DONE))
        assertEquals(4, CompanionLogic.stickerPoseIndex(CompanionPose.THINKING))
        assertEquals(5, CompanionLogic.stickerPoseIndex(CompanionPose.LISTENING))
        assertEquals(5, CompanionLogic.stickerPoseIndex(CompanionPose.CONFIRM))
        assertEquals(7, CompanionLogic.stickerPoseIndex(CompanionPose.PAUSED))
        assertEquals(8, CompanionLogic.stickerPoseIndex(CompanionPose.ERROR))
        assertEquals(2, CompanionLogic.stickerPoseIndex(CompanionPose.IDLE))
    }

    @Test fun cursorSizeMapping() {
        assertEquals(CursorSize.SMALL, CursorSize.fromId("small"))
        assertEquals(CursorSize.MEDIUM, CursorSize.fromId("medium"))
        assertEquals(CursorSize.LARGE, CursorSize.fromId("large"))
        assertEquals(CursorSize.SMALL, CursorSize.fromId(null))
        assertEquals(CursorSize.SMALL, CursorSize.fromId("huge"))
        assertEquals(listOf(44, 64, 96), CursorSize.entries.map { it.dp })
        assertEquals(
            listOf("Small", "Medium", "Large"),
            CursorSize.entries.map { it.label })
    }

    @Test fun posePriority() {
        // Countdown (risky confirm) beats everything; error/done only
        // when not running; action phase beats listening.
        assertEquals(CompanionPose.CONFIRM,
            CompanionLogic.poseFor(CursorPhase.TYPING, countdown = 1,
                listening = true, hasError = true))
        assertEquals(CompanionPose.WORKING,
            CompanionLogic.poseFor(CursorPhase.CLICK, running = true, hasError = true))
        assertEquals(CompanionPose.SCROLLING,
            CompanionLogic.poseFor(CursorPhase.SWIPE, listening = true, running = true))
        assertEquals(CompanionPose.THINKING,
            CompanionLogic.poseFor(CursorPhase.HIDDEN, listening = true,
                running = true, thinking = true))
    }
}
