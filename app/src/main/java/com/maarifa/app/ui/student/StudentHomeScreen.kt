package com.maarifa.app.ui.student

import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.maarifa.app.ui.auth.AuthViewModel
import com.maarifa.app.ui.chat.ChatScreen
import com.maarifa.app.ui.chat.ConversationListScreen
import com.maarifa.app.ui.chat.TeacherDirectoryScreen
import com.maarifa.app.ui.components.GlassNavItem
import com.maarifa.app.ui.components.LiquidGlassBottomBar

private sealed class StudentTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    data object Library : StudentTab("tab_library", "Library", Icons.Default.MenuBook)
    data object Downloads : StudentTab("tab_downloads", "Downloads", Icons.Default.CloudDownload)
    data object Subscription : StudentTab("tab_subscription", "Plan", Icons.Default.Payments)
    data object Teachers : StudentTab("tab_teachers", "Teachers", Icons.Default.School)
    data object Chats : StudentTab("tab_chats", "Chats", Icons.Default.Chat)
    data object Profile : StudentTab("tab_profile", "Profile", Icons.Default.AccountCircle)
}

private val studentTabs = listOf(
    StudentTab.Library,
    StudentTab.Downloads,
    StudentTab.Subscription,
    StudentTab.Teachers,
    StudentTab.Chats,
    StudentTab.Profile
)

@Composable
fun StudentHomeScreen(
    navController: NavHostController,
    authViewModel: AuthViewModel
) {
    val innerNav = rememberNavController()

    // Maarifa Brand Color
    val primaryGreen = Color(0xFF1E7F55)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            val backStackEntry by innerNav.currentBackStackEntryAsState()
            val currentDestination = backStackEntry?.destination
            val activeRoute = studentTabs.firstOrNull { tab ->
                currentDestination?.hierarchy?.any { it.route == tab.route } == true
            }?.route

            LiquidGlassBottomBar(
                items = studentTabs.map { tab ->
                    GlassNavItem(
                        route = tab.route,
                        label = tab.label,
                        icon = tab.icon
                    )
                },
                selectedRoute = activeRoute,
                accentColor = primaryGreen,
                onItemSelected = { route ->
                    innerNav.navigate(route) {
                        popUpTo(innerNav.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }
    ) { padding ->
        // Bottom space so scrollable content can glide behind the floating glass pill
        // while keeping bottom items reachable above it.
        val bottomClearance = padding.calculateBottomPadding() + 76.dp
        val contentPadding = PaddingValues(
            top = padding.calculateTopPadding(),
            bottom = bottomClearance
        )

        NavHost(
            navController = innerNav,
            startDestination = StudentTab.Library.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding())
        ) {
            composable(StudentTab.Library.route) {
                LibraryScreen(
                    onOpenMaterial = { id -> innerNav.navigate("student_material/$id") },
                    bottomPadding = bottomClearance
                )
            }
            composable(StudentTab.Downloads.route) {
                DownloadsScreen(
                    onOpen = { id -> innerNav.navigate("student_reader/$id") },
                    bottomPadding = bottomClearance
                )
            }
            composable(StudentTab.Subscription.route) {
                SubscriptionScreen(bottomPadding = bottomClearance)
            }
            composable(StudentTab.Teachers.route) {
                TeacherDirectoryScreen(
                    onOpenConversation = { id ->
                        innerNav.navigate("student_chat/${Uri.encode(id)}")
                    },
                    onNeedsPremium = { innerNav.navigate(StudentTab.Subscription.route) }
                )
            }
            composable(StudentTab.Chats.route) {
                ConversationListScreen(
                    onOpenConversation = { id ->
                        innerNav.navigate("student_chat/${Uri.encode(id)}")
                    }
                )
            }
            composable(
                "student_chat/{conversationId}",
                arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
            ) { entry ->
                ChatScreen(
                    conversationId = entry.arguments?.getString("conversationId").orEmpty(),
                    onBack = { innerNav.popBackStack() },
                    onNeedsPremium = { innerNav.navigate(StudentTab.Subscription.route) }
                )
            }
            composable(StudentTab.Profile.route) {
                StudentProfileScreen(
                    onSignedOut = { authViewModel.signOut() },
                    bottomPadding = bottomClearance
                )
            }
            composable(
                "student_material/{materialId}",
                arguments = listOf(navArgument("materialId") { type = NavType.StringType })
            ) { entry ->
                val materialId = entry.arguments?.getString("materialId").orEmpty()
                MaterialDetailScreen(
                    materialId = materialId,
                    onOpenReader = { innerNav.navigate("student_reader/$materialId") },
                    onNeedsSubscription = { innerNav.navigate(StudentTab.Subscription.route) }
                )
            }
            composable(
                "student_reader/{materialId}",
                arguments = listOf(navArgument("materialId") { type = NavType.StringType })
            ) { entry ->
                val materialId = entry.arguments?.getString("materialId").orEmpty()
                ReaderScreen(
                    materialId = materialId,
                    onBack = { innerNav.popBackStack() }
                )
            }
        }
    }
}
