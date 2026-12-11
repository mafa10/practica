package ar.edu.anden

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Acciones que la vista puede pedir al ViewModel. */
class BoardActions(
    val refresh: () -> Unit,
    val inspect: (Robot) -> Unit,
    val closeDetail: () -> Unit,
    val setLowBatteryOnly: (Boolean) -> Unit,
    val markReviewed: () -> Unit
)

@Composable
fun Board(state: PanelState, actions: BoardActions) {
    MaterialTheme {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Button(onClick = actions.refresh, enabled = !state.busy) { Text("Actualizar flota") }
                Text(if (state.busy) "Leyendo…" else state.status)
            }
            state.detail?.let { robot ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Ficha · ${robot.id}", style = MaterialTheme.typography.titleLarge)
                            Text("${robot.sector} · Batería ${robot.battery}%")
                            Text(if (state.detailReviewed) "✓ Revisada" else "Pendiente de revisión")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = actions.markReviewed) { Text("Marcar como revisada") }
                                OutlinedButton(onClick = actions.closeDetail) { Text("Cerrar") }
                            }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Solo batería baja (< $LOW_BATTERY_LIMIT %)", Modifier.weight(1f))
                    Switch(checked = state.lowBatteryOnly, onCheckedChange = actions.setLowBatteryOnly)
                }
            }
            item {
                val label = if (state.lowBatteryOnly) "Unidades (${state.rows.size} de ${state.total})"
                            else "Unidades (${state.rows.size})"
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
            items(state.rows, key = { it.id }) { robot ->
                OutlinedButton(onClick = { actions.inspect(robot) }, modifier = Modifier.fillMaxWidth()) {
                    val mark = if (robot.id in state.reviewed) " · ✓" else ""
                    Text("${robot.id} · ${robot.sector} · ${robot.battery}%$mark")
                }
            }
        }
    }
}
