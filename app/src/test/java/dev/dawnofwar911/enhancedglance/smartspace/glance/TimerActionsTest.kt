/*
 * Copyright (C) 2027 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.launcher.GlanceBundles
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.Action
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.Role
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerActionsTest {

    private fun actions(vararg titles: String) = titles.mapIndexed { i, t -> Action(i, t) }

    private fun roles(picks: List<TimerActions.Pick>) = picks.map { it.role }

    @Test fun classifiesEnglishClockTitles() {
        assertEquals(Role.STOP, TimerActions.classify("Stop"))
        assertEquals(Role.STOP, TimerActions.classify("STOP ALL"))
        assertEquals(Role.STOP, TimerActions.classify("Dismiss"))
        assertEquals(Role.PAUSE, TimerActions.classify("Pause"))
        assertEquals(Role.RESUME, TimerActions.classify("Resume"))
        assertEquals(Role.RESUME, TimerActions.classify("Start"))
        assertEquals(Role.CANCEL, TimerActions.classify("Cancel"))
        assertEquals(Role.CANCEL, TimerActions.classify("Delete"))
        assertEquals(Role.RESET, TimerActions.classify("Reset"))
        assertEquals(Role.RESET, TimerActions.classify("Reset all"))
        assertEquals(Role.ADD_TIME, TimerActions.classify("+1:00"))
        assertEquals(Role.ADD_TIME, TimerActions.classify("+ 1 min"))
        assertEquals(Role.ADD_TIME, TimerActions.classify("Add 1 minute"))
        assertEquals(Role.RESTART, TimerActions.classify("Restart"))
        assertEquals(Role.SNOOZE, TimerActions.classify("Snooze"))
        assertEquals(Role.OTHER, TimerActions.classify("Open"))
        assertEquals(Role.OTHER, TimerActions.classify(null))
    }

    /** "restart" holds "start"; "nonstop" holds "stop": words count only where they start. */
    @Test fun wordsMatchOnlyAtAWordStart() {
        assertEquals(Role.RESTART, TimerActions.classify("Restart"))
        assertEquals(Role.OTHER, TimerActions.classify("Nonstop"))
        assertEquals(Role.OTHER, TimerActions.classify("Upstart"))
    }

    @Test fun classifiesTheAppsOtherLanguages() {
        // German
        assertEquals(Role.STOP, TimerActions.classify("Stopp"))
        assertEquals(Role.PAUSE, TimerActions.classify("Pausieren"))
        assertEquals(Role.RESUME, TimerActions.classify("Fortsetzen"))
        assertEquals(Role.CANCEL, TimerActions.classify("Abbrechen"))
        assertEquals(Role.RESET, TimerActions.classify("Zurücksetzen"))
        assertEquals(Role.STOP, TimerActions.classify("Schließen"))
        // French
        assertEquals(Role.STOP, TimerActions.classify("Arrêter"))
        assertEquals(Role.RESUME, TimerActions.classify("Reprendre"))
        assertEquals(Role.RESET, TimerActions.classify("Réinitialiser"))
        assertEquals(Role.ADD_TIME, TimerActions.classify("Ajouter 1 min"))
        // Spanish
        assertEquals(Role.STOP, TimerActions.classify("Detener"))
        assertEquals(Role.RESUME, TimerActions.classify("Reanudar"))
        assertEquals(Role.PAUSE, TimerActions.classify("Pausar"))
        assertEquals(Role.STOP, TimerActions.classify("Descartar"))
        // Italian
        assertEquals(Role.STOP, TimerActions.classify("Interrompi"))
        assertEquals(Role.RESUME, TimerActions.classify("Riprendi"))
        assertEquals(Role.CANCEL, TimerActions.classify("Annulla"))
        // Dutch
        assertEquals(Role.STOP, TimerActions.classify("Stoppen"))
        assertEquals(Role.PAUSE, TimerActions.classify("Pauzeren"))
        assertEquals(Role.RESUME, TimerActions.classify("Hervatten"))
        // Polish
        assertEquals(Role.STOP, TimerActions.classify("Zatrzymaj"))
        assertEquals(Role.PAUSE, TimerActions.classify("Wstrzymaj"))
        assertEquals(Role.RESUME, TimerActions.classify("Wznów"))
        assertEquals(Role.CANCEL, TimerActions.classify("Usuń"))
        assertEquals(Role.STOP, TimerActions.classify("Odrzuć"))
        // Brazilian Portuguese
        assertEquals(Role.STOP, TimerActions.classify("Parar"))
        assertEquals(Role.RESUME, TimerActions.classify("Retomar"))
        assertEquals(Role.STOP, TimerActions.classify("Dispensar"))
        assertEquals(Role.RESET, TimerActions.classify("Redefinir"))
    }

    @Test fun semanticActionDecidesWhenTheTitleSaysNothing() {
        assertEquals(Role.STOP, TimerActions.classify("✕", TimerActions.SEMANTIC_MUTE))
        assertEquals(Role.CANCEL, TimerActions.classify("🗑", TimerActions.SEMANTIC_DELETE))
        // A known title wins over an odd semantic action
        assertEquals(Role.PAUSE, TimerActions.classify("Pause", TimerActions.SEMANTIC_DELETE))
    }

    @Test fun ringingNeedsStopAndNoPauseResumeOrSnooze() {
        assertTrue(TimerActions.looksRinging(actions("Stop", "+1:00"))) // AOSP / Google Clock, time's up
        assertTrue(TimerActions.looksRinging(actions("Dismiss", "Restart"))) // Samsung Clock, time's up
        assertTrue(TimerActions.looksRinging(actions("Stop all")))
        assertFalse(TimerActions.looksRinging(actions("Pause", "+1:00"))) // AOSP running
        assertFalse(TimerActions.looksRinging(actions("Pause", "Cancel"))) // Samsung running
        assertFalse(TimerActions.looksRinging(actions("Resume", "Cancel"))) // Samsung paused
        assertFalse(TimerActions.looksRinging(actions("Dismiss", "Snooze"))) // an alarm
        assertFalse(TimerActions.looksRinging(actions("Reset"))) // AOSP missed timer
        assertFalse(TimerActions.looksRinging(emptyList()))
        assertFalse(TimerActions.looksRinging(listOf(Action(0, "Stop", needsInput = true))))
    }

    @Test fun ringingPicksStopFirstAndPrimary() {
        val aosp = TimerActions.pick(State.RINGING, actions("Stop", "+1:00"))
        assertEquals(listOf(Role.STOP, Role.ADD_TIME), roles(aosp))
        assertTrue(aosp[0].primary)
        assertFalse(aosp[1].primary)
        // Samsung orders Restart first on some builds: Stop still leads
        val samsung = TimerActions.pick(State.RINGING, actions("Restart", "Dismiss"))
        assertEquals(listOf(Role.STOP, Role.RESTART), roles(samsung))
        assertEquals(1, samsung[0].action.index)
        assertTrue(samsung[0].primary)
    }

    @Test fun ringingFallsBackToCancelOrTheOnlyAction() {
        assertEquals(listOf(Role.CANCEL), roles(TimerActions.pick(State.RINGING, actions("Cancel"))))
        val only = TimerActions.pick(State.RINGING, actions("OK"))
        assertEquals(listOf(Role.STOP), roles(only))
        assertTrue(only[0].primary)
        // Two unknown actions: nothing to guess from, no buttons (the tap opens the clock app)
        assertTrue(TimerActions.pick(State.RINGING, actions("Foo", "Bar")).isEmpty())
    }

    @Test fun runningPicksPauseThenCancel() {
        assertEquals(listOf(Role.PAUSE, Role.CANCEL), roles(TimerActions.pick(State.RUNNING, actions("Pause", "Cancel"))))
        // AOSP / Google Clock offer Pause and +1:00 only
        assertEquals(listOf(Role.PAUSE, Role.ADD_TIME), roles(TimerActions.pick(State.RUNNING, actions("Pause", "+1:00"))))
        assertEquals(listOf(Role.PAUSE, Role.CANCEL), roles(TimerActions.pick(State.RUNNING, actions("+1:00", "Cancel", "Pause"))))
        assertTrue(TimerActions.pick(State.RUNNING, emptyList()).none { it.primary })
    }

    @Test fun pausedPicksResumeThenCancelOrReset() {
        assertEquals(listOf(Role.RESUME, Role.CANCEL), roles(TimerActions.pick(State.PAUSED, actions("Resume", "Cancel"))))
        assertEquals(listOf(Role.RESUME, Role.RESET), roles(TimerActions.pick(State.PAUSED, actions("Resume", "Reset"))))
        assertTrue(TimerActions.pick(State.PAUSED, actions("Open")).isEmpty())
    }

    @Test fun neverOffersAnActionThatNeedsTypedInput() {
        val picks = TimerActions.pick(State.RINGING, listOf(Action(0, "Stop", needsInput = true), Action(1, "Dismiss")))
        assertEquals(1, picks.single().action.index)
    }

    @Test fun resolvesTheActionAgainWhenPressed() {
        val now = actions("Stop", "+1:00")
        assertEquals(0, TimerActions.resolve(now, Role.STOP, 0, "Stop")?.index)
        // The app reordered its actions: found by role
        assertEquals(1, TimerActions.resolve(actions("+1:00", "Stop"), Role.STOP, 0, "Stop")?.index)
        // The timer moved on (now running): no Stop to fire
        assertNull(TimerActions.resolve(actions("Pause", "+1:00"), Role.STOP, 0, "Stop"))
        assertNull(TimerActions.resolve(emptyList(), Role.PAUSE, 0, "Pause"))
        // Stop picked as a ringing timer's only (unrecognised) action
        assertEquals(0, TimerActions.resolve(actions("OK"), Role.STOP, 0, "OK")?.index)
    }

    @Test fun normalisesCaseAndAccents() {
        assertEquals("zurucksetzen", TimerActions.normalise("Zurücksetzen"))
        assertEquals("schliessen", TimerActions.normalise("Schließen"))
        assertEquals("wylacz", TimerActions.normalise("Wyłącz"))
        assertEquals("", TimerActions.normalise(null))
    }

    @Test fun timerButtonsHaveStableIds() {
        fun timer(role: Role, i: Int) = GlanceButton(
            label = role.name,
            url = null,
            confirm = false,
            timer = GlanceButton.TimerCall("0|com.sec.android.app.clockpackage|1|null|10000", role, i, role.name),
        )
        assertEquals(
            listOf("button.timer.stop", "button.timer.restart"),
            GlanceBundles.buttonIds(listOf(timer(Role.STOP, 0), timer(Role.RESTART, 1))),
        )
    }

    @Test fun aRingingTimerStaysRingingWhileItsAppSaysSo() {
        val now = 10_000_000L
        val ringing = GlanceTimers.Timer("k", null, endsAt = now - 20 * 60_000L, ringing = true)
        // Past the 10 min grace a chronometer-only timer gets, but the app still shows it ringing
        assertEquals(GlanceTimers.State.Ringing, GlanceTimers.stateOf(ringing, now))
        assertNull(GlanceTimers.stateOf(ringing.copy(ringing = false), now))
        assertNull(GlanceTimers.stateOf(ringing, now + GlanceTimers.RINGING_HOLD_MS))
        // Ringing comes first among timers
        val running = GlanceTimers.Timer("r", null, endsAt = now + 60_000L)
        assertEquals(ringing, GlanceTimers.mostUrgent(listOf(running, ringing), now))
    }
}
