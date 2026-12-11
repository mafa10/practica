package ar.edu.anden

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET

/** Modelo de dominio: solo existe si pasó la validación. */
data class Robot(val id: String, val sector: String, val battery: Int)

/**
 * Entrada externa tal como llega de la API. Todos los campos son anulables porque
 * Gson no respeta la nulabilidad de Kotlin: no confiamos en el JSON hasta validarlo.
 */
data class RobotDto(val id: String?, val sector: String?, val battery: Int?)

interface FleetApi {
    @GET("fleet") suspend fun read(): List<RobotDto?>?
}

/** La ronda recibida no es aceptable; el mensaje está pensado para el operador. */
class InvalidRoundException(message: String) : Exception(message)

/** Punto 4: valida la ronda completa. Si un solo registro es inválido, se rechaza todo. */
object FleetValidator {
    val BATTERY_RANGE = 0..100

    fun validate(input: List<RobotDto?>?): List<Robot> {
        if (input == null) throw InvalidRoundException("Ronda rechazada: la respuesta llegó vacía o mal formada.")
        val seen = mutableSetOf<String>()
        return input.mapIndexed { index, dto ->
            val where = dto?.id?.takeIf { it.isNotBlank() } ?: "registro ${index + 1}"
            val id = dto?.id?.trim()
            if (id.isNullOrEmpty()) throw InvalidRoundException("Ronda rechazada: $where no tiene id.")
            val sector = dto.sector ?: throw InvalidRoundException("Ronda rechazada: $where no tiene sector.")
            val battery = dto.battery ?: throw InvalidRoundException("Ronda rechazada: $where no informa batería.")
            if (battery > BATTERY_RANGE.last) {
                throw InvalidRoundException("Ronda rechazada: la batería de $id es $battery %, mayor al máximo de 100 %.")
            }
            if (battery < BATTERY_RANGE.first) {
                throw InvalidRoundException("Ronda rechazada: la batería de $id es $battery %, menor al mínimo de 0 %.")
            }
            if (!seen.add(id)) throw InvalidRoundException("Ronda rechazada: el id $id está repetido.")
            Robot(id, sector, battery)
        }
    }
}

class FleetStore(context: Context) : SQLiteOpenHelper(context, "anden.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE fleet(id TEXT PRIMARY KEY, sector TEXT NOT NULL, battery INTEGER NOT NULL)")
        db.execSQL("INSERT INTO fleet VALUES ('DEMO-01','Taller (muestra)',68)")
        createReviewed(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createReviewed(db)
    }

    /** Punto 3: tabla independiente de la ronda, así reemplazar la flota no borra las revisiones. */
    private fun createReviewed(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS reviewed(id TEXT PRIMARY KEY)")
    }

    fun read(): List<Robot> = readableDatabase.rawQuery(
        "SELECT id,sector,battery FROM fleet ORDER BY id", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Robot(cursor.getString(0), cursor.getString(1), cursor.getInt(2)))
        }
    }

    fun replace(rows: List<Robot>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("fleet", null, null)
            rows.forEach { robot ->
                val values = ContentValues().apply {
                    put("id", robot.id)
                    put("sector", robot.sector)
                    put("battery", robot.battery)
                }
                db.insertOrThrow("fleet", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun reviewedIds(): Set<String> = readableDatabase.rawQuery("SELECT id FROM reviewed", null).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
    }

    /** Idempotente: marcar dos veces deja una sola fila (la PK es el id del robot). */
    fun markReviewed(id: String) {
        val values = ContentValues().apply { put("id", id) }
        writableDatabase.insertWithOnConflict("reviewed", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }
}

class FleetRepository(context: Context) {
    private val store = FleetStore(context)
    private val api = Retrofit.Builder().baseUrl("http://localhost:8765/")
        .addConverterFactory(GsonConverterFactory.create()).build().create(FleetApi::class.java)

    fun local() = store.read()

    /** Se valida ANTES de tocar SQLite: si la ronda es inválida, la copia local queda intacta. */
    suspend fun refresh(): List<Robot> {
        val rows = FleetValidator.validate(api.read())
        store.replace(rows)
        return local()
    }

    fun reviewed() = store.reviewedIds()
    fun markReviewed(id: String) = store.markReviewed(id)
    fun close() = store.close()
}
