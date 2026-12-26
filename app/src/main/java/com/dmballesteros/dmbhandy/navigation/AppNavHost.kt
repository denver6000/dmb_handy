package com.dmballesteros.dmbhandy.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterScreen
import com.dmballesteros.dmbhandy.ui.workshop.WorkshopScreen

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            // TODO: edit and delete a printer from here
            WorkshopScreen(onAddPrinter = { navController.navigate(EditPrinterRoute()) })
        }
        composable<EditPrinterRoute> {
            EditPrinterScreen(onDone = navController::popBackStack)
        }
    }
}
