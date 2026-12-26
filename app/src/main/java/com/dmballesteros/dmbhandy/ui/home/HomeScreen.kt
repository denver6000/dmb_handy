package com.dmballesteros.dmbhandy.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme

@Composable
fun HomeScreen(
    onAddPrinter: () -> Unit,
    onEditPrinter: (Long) -> Unit, // TODO: call this from each row's menu, next to Delete
    onOpenPrinter: (Long) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val printers by viewModel.printers.collectAsStateWithLifecycle()
    HomeContent(printers, onAddPrinter, onOpenPrinter)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    printers: List<PrinterProfile>?,
    onAddPrinter: () -> Unit,
    onOpenPrinter: (Long) -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Printers") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddPrinter) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = "Add printer")
            }
        },
    ) { innerPadding ->
        if (printers?.isEmpty() == true) {
            Text(
                "No printers yet. Tap + to add one.",
                Modifier.padding(innerPadding).padding(16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = innerPadding) {
            items(printers.orEmpty(), key = { it.id }) { printer ->
                PrinterRow(printer, onClick = { onOpenPrinter(printer.id) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun PrinterRow(printer: PrinterProfile, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(printer.name) },
        supportingContent = {
            val model = PrinterModel.fromSerial(printer.serial)
            Text(listOfNotNull(model?.label, printer.host).joinToString(" · "))
        },
        leadingContent = { Icon(painterResource(R.drawable.ic_printer), contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Preview
@Composable
private fun HomePreview() {
    DMBHandyTheme {
        HomeContent(
            printers = listOf(
                PrinterProfile(1, "Garage P1S", "192.168.1.20", "01P00A000000000"),
                PrinterProfile(2, "Office", "192.168.1.21", "03900B000000000"),
            ),
            onAddPrinter = {},
            onOpenPrinter = {},
        )
    }
}
