/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.ui.miuix

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Base activity for the Miuix (HyperOS style) Compose UI.
 *
 * Inherits the Gadgetbridge theme/language/quit handling from [AbstractGBActivity]
 * and hosts a [MiuixTheme] Compose surface. New screens should extend this class
 * and implement [MiuixContent].
 */
abstract class AbstractMiuixActivity : AbstractGBActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            val controller = remember(dark) {
                ThemeController(ColorSchemeMode.System, isDark = dark)
            }
            MiuixTheme(controller = controller) {
                MiuixContent()
            }
        }
    }

    /**
     * The Compose content of this screen, rendered inside [MiuixTheme].
     */
    @Composable
    protected abstract fun MiuixContent()
}
