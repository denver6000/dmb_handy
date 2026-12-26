package com.dmballesteros.dmbhandy.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterScreen
import com.dmballesteros.dmbhandy.ui.home.HomeScreen
import com.dmballesteros.dmbhandy.ui.printer.PrinterScreen

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                onAddPrinter = { navController.navigate(EditPrinterRoute()) },
                onEditPrinter = { id -> navController.navigate(EditPrinterRoute(id)) },
                onOpenPrinter = { id -> navController.navigate(PrinterRoute(id)) },
            )
        }
        composable<EditPrinterRoute> {
            EditPrinterScreen(onDone = navController::popBackStack)
        }
        composable<PrinterRoute> {
            PrinterScreen(onBack = navController::popBackStack)
        }
    }
}
