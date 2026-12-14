package nl.onetube

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import nl.onetube.ui.theme.OneTubeTheme
import nl.onetube.ui.theme.parseHexColorOrDefault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeAccentAndManifestTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun manifestEnablesCleartextLanTrafficDisablesBackupAndDeclaresPostNotifications() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val appInfo = context.applicationInfo

        assertEquals("nl.onetube", context.packageName)
        assertTrue(
            "usesCleartextTraffic must be true for LAN HTTP",
            (appInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0
        )
        assertFalse(
            "allowBackup must be false to protect Keystore tokens",
            (appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            "POST_NOTIFICATIONS must be declared in AndroidManifest.xml",
            Manifest.permission.POST_NOTIFICATIONS in perms
        )
    }

    @Test
    fun switchingAccentColorImmediatelyUpdatesPrimaryAndNavigationBarColors() {
        var accentHex by mutableStateOf("#3E8BFF")
        var observedPrimary: Color = Color.Unspecified
        var observedIndicator: Color = Color.Unspecified

        composeRule.setContent {
            OneTubeTheme(themeMode = "amoled_dark", accentHex = accentHex) {
                observedPrimary = MaterialTheme.colorScheme.primary
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                observedIndicator = navColors.selectedIndicatorColor
                NavigationBar {
                    NavigationBarItem(
                        selected = true,
                        onClick = {},
                        icon = {},
                        label = { Text("Home") },
                        colors = navColors
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(parseHexColorOrDefault("#3E8BFF"), observedPrimary)
        assertEquals(parseHexColorOrDefault("#3E8BFF").copy(alpha = 0.18f), observedIndicator)

        // Live accent switch (as done in Settings)
        composeRule.runOnUiThread {
            accentHex = "#FF2D55"
        }
        composeRule.waitForIdle()
        assertEquals(parseHexColorOrDefault("#FF2D55"), observedPrimary)
        assertEquals(parseHexColorOrDefault("#FF2D55").copy(alpha = 0.18f), observedIndicator)
    }
}
