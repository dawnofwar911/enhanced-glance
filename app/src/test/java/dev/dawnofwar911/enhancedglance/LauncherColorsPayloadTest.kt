/*
 * Copyright (C) 2026 dawnofwar911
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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.core.protocol.LauncherColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherColorsPayloadTest {

    /** A full payload: every role, light = 0xFF000000 + index, dark = 0xFF100000 + index. */
    private fun payload(version: Any? = LauncherColors.VERSION): Map<String, Any?> = buildMap {
        put(LauncherColors.KEY_VERSION, version)
        put(LauncherColors.KEY_UPDATED_AT, 1234L)
        put(LauncherColors.KEY_SOURCE, LauncherColors.SOURCE_SYSTEM)
        LauncherColors.ROLES.forEachIndexed { i, role ->
            put(LauncherColors.lightKey(role), (0xFF000000L + i).toInt())
            put(LauncherColors.darkKey(role), (0xFF100000L + i).toInt())
        }
    }

    @Test fun decodesEveryRoleBothThemes() {
        val s = decodeLauncherScheme(payload()::get)!!
        assertEquals(LauncherColors.ROLES.size, s.light.size)
        assertEquals(LauncherColors.ROLES.size, s.dark.size)
        val i = LauncherColors.ROLES.indexOf("surfaceContainer")
        assertEquals((0xFF000000L + i).toInt(), s.roles(dark = false)["surfaceContainer"])
        assertEquals((0xFF100000L + i).toInt(), s.roles(dark = true)["surfaceContainer"])
        assertEquals(1234L, s.updatedAt)
        assertEquals(LauncherColors.SOURCE_SYSTEM, s.source)
    }

    @Test fun otherVersionOrNoVersionIsIgnored() {
        assertNull(decodeLauncherScheme(payload(version = 2)::get))
        assertNull(decodeLauncherScheme(payload(version = null)::get))
    }

    @Test fun missingRolesAreLeftOutAndEmptySideIsRejected() {
        val partial = payload().filterKeys { it != LauncherColors.darkKey("scrim") }
        val s = decodeLauncherScheme(partial::get)!!
        assertNull(s.dark["scrim"])
        assertNotNull(s.light["scrim"])
        val noDark = payload().filterKeys { !it.startsWith("dark.") }
        assertNull(decodeLauncherScheme(noDark::get))
    }

    @Test fun wrongTypesAreIgnored() {
        val p = payload().toMutableMap()
        p[LauncherColors.lightKey("primary")] = "red"
        assertNull(decodeLauncherScheme(p::get)!!.light["primary"])
    }

    @Test fun systemIsTheDefaultAndTheOptionNeedsOrigamiAsHome() {
        val s = decodeLauncherScheme(payload()::get)
        // Origami not home: the setting is hidden and System is used, whatever is stored.
        assertEquals(ColourChoice.SYSTEM_HIDDEN, colourChoice(ColourSource.LAUNCHER, origamiIsHome = false, scheme = s))
        assertEquals(ColourChoice.SYSTEM_HIDDEN, colourChoice(ColourSource.SYSTEM, origamiIsHome = false, scheme = s))
        // Origami home: shown; System unless chosen.
        assertEquals(ColourChoice.SYSTEM, colourChoice(ColourSource.SYSTEM, origamiIsHome = true, scheme = s))
        assertEquals(ColourChoice.SYSTEM, colourChoice("", origamiIsHome = true, scheme = s))
        assertEquals(ColourChoice.LAUNCHER, colourChoice(ColourSource.LAUNCHER, origamiIsHome = true, scheme = s))
        // Chosen, Origami home but publishes nothing (older Origami): falls back to System colours.
        assertEquals(ColourChoice.LAUNCHER_UNAVAILABLE, colourChoice(ColourSource.LAUNCHER, origamiIsHome = true, scheme = null))
    }

    @Test fun storedChoiceComesBackWhenOrigamiIsHomeAgain() {
        val s = decodeLauncherScheme(payload()::get)
        val stored = ColourSource.LAUNCHER
        assertEquals(ColourChoice.LAUNCHER, colourChoice(stored, true, s))
        assertEquals(ColourChoice.SYSTEM_HIDDEN, colourChoice(stored, false, s))
        assertEquals(ColourChoice.LAUNCHER, colourChoice(stored, true, s))
    }
}
