package com.dmballesteros.dmbhandy.ui.edit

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
fun EditPrinterScreen(
    onDone: () -> Unit,
    viewModel: EditPrinterViewModel = hiltViewModel(),
) {
    val title = if (viewModel.isEditing) "Edit printer" else "Add printer"

    Scaffold(topBar = { TopAppBar(title = { Text(title) }) }) { innerPadding ->
        // TODO: replace this with the form: name, IP address, serial, access code, Save
        Column(Modifier.padding(innerPadding).padding(16.dp)) {
            Button(onClick = onDone) { Text("Back") }
        }
    }
}
