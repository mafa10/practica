package ar.edu.anden

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val LOW_BATTERY_LIMIT = 30

/** Estado que la vista dibuja. Se DERIVA de las fuentes de verdad; nunca se guarda una copia del robot. */
data class PanelState(
    val rows: List<Robot> = emptyList(),      // lista visible (ya filtrada)
    val total: Int = 0,                       // unidades en la ronda, sin filtro
    val lowBatteryOnly: Boolean = false,
    val detail: Robot? = null,
    val detailReviewed: Boolean = false,
    val reviewed: Set<String> = emptySet(),
    val busy: Boolean = false,
    val status: String = ""
)

private data class LoadStatus(val busy: Boolean = false, val status: String = "")

class PanelModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val repo = FleetRepository(app)

    // Fuentes de verdad
    private val fleet = MutableStateFlow<List<Robot>>(emptyList())             // ronda completa (SQLite)
    private val reviewed = MutableStateFlow<Set<String>>(emptySet())           // ids revisados (SQLite)
    private val activity = MutableStateFlow(LoadStatus())
    private val lowBatteryOnly = saved.getStateFlow(KEY_LOW_BATTERY, false)    // sobrevive rotación y muerte de proceso
    private val selectedId = saved.getStateFlow<String?>(KEY_SELECTED, null)   // la ficha sigue a la unidad por id

    val state: StateFlow<PanelState> = combine(fleet, reviewed, lowBatteryOnly, selectedId, activity) { all, done, lowOnly, id, act ->
        val detail = id?.let { sel -> all.firstOrNull { it.id == sel } }  // se busca en la ronda completa, no en la filtrada
        PanelState(
            rows = if (lowOnly) all.filter { it.battery < LOW_BATTERY_LIMIT } else all,
            total = all.size,
            lowBatteryOnly = lowOnly,
            detail = detail,
            detailReviewed = detail != null && detail.id in done,
            reviewed = done,
            busy = act.busy,
            status = act.status
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PanelState())

    init { load(false) }

    fun inspect(robot: Robot) { saved[KEY_SELECTED] = robot.id }

    fun closeDetail() { saved[KEY_SELECTED] = null }

    /** Filtrar solo cambia la lista: no toca la red, ni la ficha, ni SQLite. */
    fun setLowBatteryOnly(enabled: Boolean) { saved[KEY_LOW_BATTERY] = enabled }

    fun markReviewed() {
        val id = selectedId.value ?: return
        viewModelScope.launch {
            reviewed.value = withContext(Dispatchers.IO) {
                repo.markReviewed(id)
                repo.reviewed()
            }
        }
    }

    fun load(remote: Boolean) {
        if (activity.value.busy) return
        activity.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val (rows, done) = withContext(Dispatchers.IO) {
                    (if (remote) repo.refresh() else repo.local()) to repo.reviewed()
                }
                fleet.value = rows
                reviewed.value = done
                // Si la unidad seleccionada ya no está en la ronda, se cierra su ficha.
                if (selectedId.value != null && rows.none { it.id == selectedId.value }) closeDetail()
                activity.update {
                    it.copy(status = if (remote) "Actualización recibida (${rows.size} unidades)" else "Copia local")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (invalid: InvalidRoundException) {
                activity.update { it.copy(status = "${invalid.message} Se conserva la última copia válida.") }
            } catch (offline: java.io.IOException) {
                Log.w("Anden", "Sin conexión con la API", offline)
                activity.update {
                    it.copy(status = "Sin conexión con el servidor (localhost:8765). Se muestra la copia local. " +
                        "Verificá que el simulador esté corriendo y que esté activo adb reverse tcp:8765 tcp:8765.")
                }
            } catch (error: Exception) {
                Log.w("Anden", "Lectura fallida", error)
                activity.update { it.copy(status = "Lectura fallida (${error.javaClass.simpleName}). Se muestra la copia local. Podés reintentar.") }
            } finally {
                activity.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() { repo.close() }

    private companion object {
        const val KEY_LOW_BATTERY = "lowBatteryOnly"
        const val KEY_SELECTED = "selectedId"
    }
}
