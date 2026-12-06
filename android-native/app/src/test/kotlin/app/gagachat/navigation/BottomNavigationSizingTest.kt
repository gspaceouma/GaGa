package app.gagachat.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The three primary destinations (Chat, Calls, Me) stay available on compact screens. */
class BottomNavigationSizingTest {
    @Test fun threeTabsKeepFullLabelsOnSmallPhones() {
        // 3 targets fit at 320dp; labels only compact at extreme widths.
        assertFalse(useCompactBottomLabels(320f, 1f))
        assertFalse(useCompactBottomLabels(349f, 1f))
        assertFalse(useCompactBottomLabels(360f, 1f))
        assertTrue(useCompactBottomLabels(260f, 1f))
    }

    @Test fun accessibilityScaleKeepsNavigationTouchableWithoutCrowding() {
        assertTrue(useCompactBottomLabels(412f, 1.9f))
        assertTrue(useCompactBottomLabels(600f, 2f))
        assertFalse(useCompactBottomLabels(412f, 1.6f))
        assertFalse(useCompactBottomLabels(412f, 1.15f))
    }

    @Test fun threePrimaryDestinationsShowBottomNavigation() {
        assertTrue(shouldShowBottomTabs(app.gagachat.feature.home.navigation.HomeRoutes.HOME, false))
        assertTrue(shouldShowBottomTabs(app.gagachat.feature.calls.navigation.CallRoutes.CALL_HISTORY, false))
        assertTrue(shouldShowBottomTabs(app.gagachat.feature.profile.navigation.MeRoutes.ME, false))
    }

    @Test fun retiredTabsAndDetailRoutesHideBottomNavigation() {
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.groups.GroupsRoutes.GROUPS, false))
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.wallet.WalletRoutes.WALLET, false))
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.settings.navigation.SettingsRoutes.SECURITY_HUB, false))
        assertFalse(shouldShowBottomTabs("today/home", false))
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.profile.navigation.ProfileRoutes.PROFILE, false))
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.profile.navigation.ProfileRoutes.profile("another-user"), false))
    }

    @Test fun keyboardAndDetailRoutesHideBottomNavigation() {
        assertTrue(shouldShowBottomTabs(app.gagachat.feature.home.navigation.HomeRoutes.HOME, false))
        assertFalse(shouldShowBottomTabs(app.gagachat.feature.home.navigation.HomeRoutes.HOME, true))
        assertFalse(shouldShowBottomTabs("chat/room/123", false))
        assertFalse(shouldShowBottomTabs("people/requests", false))
        assertFalse(shouldShowBottomTabs("people/requests", true))
    }
}
