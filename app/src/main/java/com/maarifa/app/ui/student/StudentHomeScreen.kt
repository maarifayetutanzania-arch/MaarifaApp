package com.maarifa.app.ui.student

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.net.Uri
import com.maarifa.app.ui.auth.AuthViewModel
import com.maarifa.app.ui.chat.ChatScreen
import com.maarifa.app.ui.chat.ConversationListScreen
import com.maarifa.app.ui.chat.TeacherDirectoryScreen

private sealed class StudentTab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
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

    // Maarifa Brand Colors
    val primaryGreen = Color(0xFF1E7F55)
    val lightGreenContainer = Color(0xFFE8F5E9)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            val backStackEntry by innerNav.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination
            Column {
                HorizontalDivider(color = Color(0xFFE0E0E0), thickness = 1.dp)
                NavigationBar(
                    containerColor = Color.White,
                    tonalElevation = 8.dp
                ) {
                    studentTabs.forEach { tab ->
                        val selected = currentRoute?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                innerNav.navigate(tab.route) {
                                    popUpTo(innerNav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = primaryGreen,
                                selectedTextColor = primaryGreen,
                                indicatorColor = lightGreenContainer,
                                unselectedIconColor = Color.Gray,
                                unselectedTextColor = Color.Gray
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = innerNav,
            startDestination = StudentTab.Library.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(StudentTab.Library.route) {
                LibraryScreen(onOpenMaterial = { id -> innerNav.navigate("student_material/$id") })
            }
            composable(StudentTab.Downloads.route) {
                DownloadsScreen(onOpen = { id -> innerNav.navigate("student_reader/$id") })
            }
            composable(StudentTab.Subscription.route) { SubscriptionScreen() }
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
                StudentProfileScreen(onSignedOut = { authViewModel.signOut() }) 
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
                ReaderScreen(materialId = materialId, onBack = { innerNav.popBackStack() })
            }
        }
    }
}
