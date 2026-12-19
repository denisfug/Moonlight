package com.moonlight.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moonlight.android.ui.screens.*
import com.moonlight.android.ui.theme.MoonlightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoonlightTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MoonlightApp()
                }
            }
        }
    }
}

@Composable
fun MoonlightApp() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "home") {
        composable("home")     { HomeScreen(navController) }
        composable("music")    { MusicScreen(navController) }
        composable("radio")    { RadioScreen(navController) }
        composable("movies")   { CatalogScreen(navController, "movie") }
        composable("series")   { CatalogScreen(navController, "series") }
        composable("library")  { LibraryScreen(navController) }
        composable("settings") { SettingsScreen(navController) }
        composable("sources") { SourcesScreen(navController) }
        composable("account") { AccountScreen(navController) }
        composable("addons") { AddonsScreen(navController) }
        composable("scrobble") { ScrobbleScreen(navController) }
        composable("playlists") { PlaylistsScreen(navController) }
        composable(
            "playlist/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id") ?: 0L
            PlaylistDetailScreen(navController, id)
        }
        composable("player") { PlayerScreen(navController) }
    }
}
