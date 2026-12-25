package com.dmballesteros.dmbhandy.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddPrinter: () -> Unit,
    onEditPrinter: (Long) -> Unit,
    onOpenPrinter: (Long) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    Scaffold(topBar = { TopAppBar(title = { Text("Printers") }) }) { innerPadding ->
        // TODO: replace these buttons with the list of saved printers
        Column(Modifier.padding(innerPadding).padding(16.dp)) {
            Button(onClick = onAddPrinter) { Text("Add printer") }
            Button(onClick = { onEditPrinter(1) }) { Text("Edit printer 1") }
            Button(onClick = { onOpenPrinter(1) }) { Text("Open printer 1") }
        }
    }
}
