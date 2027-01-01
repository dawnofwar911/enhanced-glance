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

import java.text.Normalizer
import java.util.Locale

/**
 * Enhanced Glance: the buttons a phone timer's card offers, taken from the clock app's own
 * notification actions (Notification.actions), so a press fires the clock app's own
 * PendingIntent: Stop on a ringing timer, Pause / Cancel on a running one, Resume / Cancel on a
 * paused one.
 *
 * What the clock apps put there (source / evidence):
 * - AOSP DeskClock (TimerNotificationBuilder): running "Pause" + "+1:00"; paused "Resume" +
 *   "Reset"; ringing (heads-up, full-screen) "Stop" + "+1:00"; several ringing "Stop all";
 *   missed "Reset". No semantic actions, all service PendingIntents.
 * - Google Clock: built from the same code; same titles in the phone's language.
 * - Samsung Clock: running "Pause" + "Cancel"; paused "Resume" + "Cancel"; ringing "Dismiss"
 *   (and "Restart" on some builds), per Samsung's own support pages.
 *
 * Few apps set Notification.Action.getSemanticAction() on these, so it is read first and the
 * title (in any of the app's 8 languages, plus a few common others) decides the rest. Actions that
 * need typed input (RemoteInput) are never offered. Pure logic, no Android types: unit tested.
 */
object TimerActions {

    /** What an action does, as far as the timer card is concerned. */
    enum class Role {
        /** Stops a ringing timer ("Stop", "Dismiss", "Turn off"). */
        STOP,
        PAUSE,
        RESUME,
        /** Ends a running or paused timer ("Cancel", "Delete"). */
        CANCEL,
        /** Puts the timer back to its full length ("Reset"). */
        RESET,
        /** "+1:00", "Add 1 minute". */
        ADD_TIME,
        /** Starts the same timer again ("Restart"). */
        RESTART,
        /** An alarm's snooze: marks a notification as an alarm, never a timer. */
        SNOOZE,
        OTHER,
    }

    /** What the card is showing. */
    enum class State { RUNNING, PAUSED, RINGING }

    /**
     * One of the notification's actions: its [index] in Notification.actions, [title], semantic
     * action (Notification.Action.SEMANTIC_ACTION_*), whether it asks for typed input, and whether
     * its PendingIntent opens an activity.
     */
    data class Action(
        val index: Int,
        val title: String,
        val semantic: Int = SEMANTIC_NONE,
        val needsInput: Boolean = false,
        val opensActivity: Boolean = false,
    ) {
        val role: Role get() = classify(title, semantic)
    }

    /** A button the card shows: the action it fires, and whether it is the one to press (Stop). */
    data class Pick(val action: Action, val role: Role, val primary: Boolean)

    // Notification.Action.SEMANTIC_ACTION_* (stable framework values).
    const val SEMANTIC_NONE = 0
    const val SEMANTIC_DELETE = 4
    const val SEMANTIC_MUTE = 6

    const val MAX_BUTTONS = 2

    // Lower-case, accents removed (see [normalise]). Word starts, matched as whole words or prefixes.
    private val SNOOZE = listOf(
        "snooze", "schlummer", "snooze", "repeter", "repetir", "posponer", "aplazar", "ripeti",
        "rinvia", "posticipa", "sluimer", "uitstellen", "drzemka", "odloz", "soneca", "adiar",
    )
    private val RESTART = listOf(
        "restart", "start again", "neu starten", "neustart", "erneut starten", "redemarrer",
        "relancer", "recommencer", "reiniciar", "volver a empezar", "riavvia", "ricomincia",
        "opnieuw starten", "herstarten", "uruchom ponownie", "zacznij od nowa", "restartuj",
        "recomecar", "comecar de novo",
    )
    private val RESET = listOf(
        "reset", "zurucksetzen", "reinitialiser", "restablecer", "restaurar", "reimposta",
        "azzera", "opnieuw instellen", "resetten", "resetuj", "zeruj", "redefinir", "zerar",
    )
    private val CANCEL = listOf(
        "cancel", "delete", "remove", "abbrechen", "loschen", "entfernen", "annuler", "supprimer",
        "cancelar", "eliminar", "borrar", "annulla", "elimina", "cancella", "annuleren",
        "verwijderen", "anuluj", "usun", "excluir", "remover", "apagar",
    )
    private val STOP = listOf(
        "stop", "dismiss", "turn off", "silence", "mute", "done", "stopp", "beenden", "ausschalten",
        "verwerfen", "schliessen", "arreter", "arret", "ignorer", "desactiver", "fermer", "couper",
        "detener", "parar", "descartar", "desactivar", "silenciar", "interrompi", "ferma",
        "ignora", "disattiva", "chiudi", "stoppen", "negeren", "uitzetten", "sluiten",
        "zatrzymaj", "odrzuc", "wylacz", "zamknij", "dispensar", "desativar", "fechar",
    )
    private val PAUSE = listOf(
        "pause", "pausieren", "anhalten", "pausar", "pausa", "metti in pausa", "pauzeren", "pauze",
        "wstrzymaj", "pauzuj", "pauza",
    )
    private val RESUME = listOf(
        "resume", "start", "continue", "play", "fortsetzen", "weiter", "starten", "reprendre",
        "demarrer", "continuer", "reanudar", "continuar", "iniciar", "riprendi", "avvia",
        "continua", "hervatten", "doorgaan", "wznow", "kontynuuj", "uruchom", "retomar",
    )
    private val ADD_WORDS = listOf(
        "add", "hinzufugen", "ajouter", "anadir", "agregar", "aggiungi", "toevoegen", "dodaj",
        "adicionar", "mais 1",
    )
    private val PLUS_TIME = Regex("""^\s*\+\s*\d""")

    /** The role of an action titled [title] with semantic action [semantic]. */
    fun classify(title: String?, semantic: Int = SEMANTIC_NONE): Role {
        val t = normalise(title)
        // Order matters: "restart" holds "start", "start again" holds "start", "+1:00" holds no word.
        if (has(t, SNOOZE)) return Role.SNOOZE
        if (PLUS_TIME.containsMatchIn(t) || has(t, ADD_WORDS) && t.any { it.isDigit() }) return Role.ADD_TIME
        if (has(t, RESTART)) return Role.RESTART
        if (has(t, RESET)) return Role.RESET
        if (has(t, PAUSE)) return Role.PAUSE
        if (has(t, RESUME)) return Role.RESUME
        if (has(t, CANCEL)) return Role.CANCEL
        if (has(t, STOP)) return Role.STOP
        return when (semantic) {
            SEMANTIC_MUTE -> Role.STOP
            SEMANTIC_DELETE -> Role.CANCEL
            else -> Role.OTHER
        }
    }

    /**
     * Whether the actions are a ringing timer's: something that stops it, and nothing that
     * pauses, resumes or snoozes it (a running timer offers Pause, a paused one Resume, a ringing
     * alarm Snooze). The caller still needs other evidence that it is a timer at all.
     */
    fun looksRinging(actions: List<Action>): Boolean {
        val roles = actions.filterNot { it.needsInput }.map { it.role }
        if (roles.isEmpty()) return false
        if (roles.any { it == Role.PAUSE || it == Role.RESUME || it == Role.SNOOZE }) return false
        return roles.any { it == Role.STOP }
    }

    /**
     * Up to [MAX_BUTTONS] buttons for a timer in [state], in the order shown:
     * - ringing: Stop first (primary; else Cancel / Reset, else the app's only action), then +1:00
     *   or Restart when the app offers one;
     * - running: Pause, then Cancel (else Reset, Stop, +1:00);
     * - paused: Resume, then Cancel (else Reset, Stop).
     * Nothing when the app offers none of these: a tap on the card still opens the clock app.
     */
    fun pick(state: State, actions: List<Action>): List<Pick> {
        val usable = actions.filterNot { it.needsInput }
        fun first(vararg roles: Role): Pick? = roles.firstNotNullOfOrNull { role ->
            usable.firstOrNull { it.role == role }?.let { Pick(it, role, primary = false) }
        }
        val picks = when (state) {
            State.RINGING -> {
                val stop = first(Role.STOP, Role.CANCEL, Role.RESET)
                    ?: usable.singleOrNull()?.takeIf { it.role == Role.OTHER }?.let { Pick(it, Role.STOP, primary = false) }
                listOfNotNull(stop?.copy(primary = true), stop?.let { first(Role.ADD_TIME, Role.RESTART) })
            }
            State.RUNNING -> {
                val pause = first(Role.PAUSE)
                listOfNotNull(pause, first(Role.CANCEL, Role.RESET, Role.STOP, Role.ADD_TIME))
            }
            State.PAUSED -> listOfNotNull(first(Role.RESUME), first(Role.CANCEL, Role.RESET, Role.STOP))
        }
        return picks.distinctBy { it.action.index }.take(MAX_BUTTONS)
    }

    /**
     * The action to fire for a button made for [role] from the action at [index] titled [title],
     * looked up again in the notification as it is now: the same index when it still has that
     * role, else the first action with the role. Null when the timer has moved on (no such action).
     */
    fun resolve(actions: List<Action>, role: Role, index: Int, title: String): Action? {
        val usable = actions.filterNot { it.needsInput }
        usable.firstOrNull { it.index == index && it.title == title }?.let { return it }
        // A ringing timer's Stop picked as the app's only action has no recognised role.
        if (role == Role.STOP && usable.size == 1 && usable[0].role == Role.OTHER && usable[0].index == index) return usable[0]
        return usable.firstOrNull { it.role == role }
    }

    /** Lower case, accents off ("Zurücksetzen" -> "zurucksetzen", "Arrêter" -> "arreter"), "ß" -> "ss". */
    fun normalise(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val lower = text.trim().lowercase(Locale.ROOT).replace("ß", "ss").replace("ł", "l")
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(COMBINING, "")
    }

    private val COMBINING = Regex("""\p{Mn}+""")

    /** Whether [text] has one of [words] at a word start ("stop" in "stop all", not in "nonstop"). */
    private fun has(text: String, words: List<String>): Boolean = words.any { w -> startsWord(text, w) }

    private fun startsWord(text: String, word: String): Boolean {
        var at = text.indexOf(word)
        while (at >= 0) {
            if (at == 0 || !text[at - 1].isLetterOrDigit()) return true
            at = text.indexOf(word, at + 1)
        }
        return false
    }
}
