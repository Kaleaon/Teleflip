package com.teleflip.app.media

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnimationMotionPolicyTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun tearDown() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun defaultsAllowAutoPlayAnimations() {
        assertFalse(AnimationMotionPolicy.isReduceMotionEnabled(context))
        assertFalse(AnimationMotionPolicy.isSystemReduceMotionEnabled(context))
        assertFalse(AnimationMotionPolicy.shouldReduceMotion(context))
        assertTrue(AnimationMotionPolicy.shouldAutoPlayAnimations(context))
    }

    @Test
    fun inAppReduceMotionPersistsInTeleflipPrefsAndDisablesAutoPlay() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, true)

        val prefs = context.getSharedPreferences(AnimationMotionPolicy.PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue(prefs.getBoolean(AnimationMotionPolicy.KEY_REDUCE_MOTION_ENABLED, false))
        assertTrue(AnimationMotionPolicy.isReduceMotionEnabled(context))
        assertTrue(AnimationMotionPolicy.shouldReduceMotion(context))
        assertFalse(AnimationMotionPolicy.shouldAutoPlayAnimations(context))
    }

    @Test
    fun systemAnimatorDurationScaleZeroEnablesReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        assertTrue(AnimationMotionPolicy.isSystemReduceMotionEnabled(context))
        assertTrue(AnimationMotionPolicy.shouldReduceMotion(context))
        assertFalse(AnimationMotionPolicy.shouldAutoPlayAnimations(context))
    }
}
