package com.iqra.quran.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.quran.R
import com.iqra.quran.ui.theme.LocalIqraColors

/**
 * The small set of places a reader can deliberately return to.
 *
 * Child flows such as Reader, Live, reports and diagnostics deliberately do not
 * use this shell: they have their own back and session-lifecycle contracts.
 */
enum class AppDestination(
    val labelRes: Int,
    val icon: ImageVector,
) {
    Read(R.string.home_doors_read, Icons.Outlined.AutoStories),
    Practice(R.string.nav_practice, Icons.Outlined.ShowChart),
    Insights(R.string.insights_title, Icons.Outlined.Insights),
    Settings(R.string.settings_title, Icons.Outlined.Tune),
}

/**
 * A task-first app shell. Compact screens get a labelled bottom bar; wider
 * screens get a rail so the primary destinations do not consume vertical space.
 * A null destination renders the content without adding any chrome.
 */
@Composable
fun AppShell(
    destination: AppDestination?,
    onNavigate: (AppDestination) -> Unit,
    content: @Composable () -> Unit,
) {
    if (destination == null) {
        content()
        return
    }
    val c = LocalIqraColors.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = c.surface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    AppDestination.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = dest == destination,
                            onClick = { if (dest != destination) onNavigate(dest) },
                            icon = {
                                Icon(
                                    dest.icon,
                                    contentDescription = stringResource(dest.labelRes),
                                )
                            },
                            label = {
                                Text(
                                    stringResource(dest.labelRes),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = c.gold,
                                selectedTextColor = c.ink,
                                unselectedIconColor = c.inkFaint,
                                unselectedTextColor = c.inkMuted,
                                indicatorColor = c.accentSoft,
                            ),
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding()) { content() }
            }
        } else {
            Scaffold(
                containerColor = c.ground,
                // Each destination already owns its status-bar insets. The
                // shell only reserves space for its own bottom bar.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    NavigationBar(
                        containerColor = c.surface,
                        tonalElevation = 0.dp,
                    ) {
                        AppDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = dest == destination,
                                onClick = { if (dest != destination) onNavigate(dest) },
                                icon = {
                                    Icon(
                                        dest.icon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(dest.labelRes),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = c.gold,
                                    selectedTextColor = c.ink,
                                    unselectedIconColor = c.inkFaint,
                                    unselectedTextColor = c.inkMuted,
                                    indicatorColor = c.accentSoft,
                                ),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) { content() }
            }
        }
    }
}
