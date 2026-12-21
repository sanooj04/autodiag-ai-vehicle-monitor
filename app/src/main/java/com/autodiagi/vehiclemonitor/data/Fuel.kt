package com.autodiagi.vehiclemonitor.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "fill_ups", indices = [Index("vehicleId")])
data class FillUp(@PrimaryKey(autoGenerate = true) val id: Long = 0, val vehicleId: String,
    val recordedAt: Long, val km: Double, val liters: Double, val price: Double, val currency: String,
    val full: Boolean, val indicated: Double? = null)

@Dao
interface FuelDao {
    @Query("SELECT * FROM fill_ups WHERE vehicleId=:vehicle ORDER BY km DESC, id DESC")
    fun history(vehicle: String): Flow<List<FillUp>>
    @Insert suspend fun insert(row: FillUp)
    @Query("DELETE FROM fill_ups WHERE vehicleId=:vehicle AND id=:id")
    suspend fun delete(vehicle: String, id: Long)
}

internal data class TankPeriod(val distance: Double, val liters: Double, val cost: Double?, val currency: String,
    val factor: Double?) {
    val economy get() = distance / liters
}

internal fun tankPeriods(rows: List<FillUp>): List<TankPeriod> {
    require(rows.map { it.vehicleId }.distinct().size <= 1)
    val ordered = rows.sortedWith(compareBy<FillUp> { it.km }.thenBy { it.id })
    return ordered.indices.filter { ordered[it].full }.zipWithNext().mapNotNull { (a,b) ->
        val fills = ordered.subList(a+1,b+1)
        val distance = ordered[b].km - ordered[a].km
        val liters = fills.sumOf { it.liters }
        if (distance <= 0 || liters <= 0 || !distance.isFinite() || !liters.isFinite()) return@mapNotNull null
        val currency = ordered[b].currency
        val cost = if (fills.all { it.currency == currency }) fills.sumOf { it.liters * it.price } else null
        val factor = ordered[b].indicated?.takeIf { it > 0 }?.let { liters / it }
        TankPeriod(distance, liters, cost, currency, factor)
    }.reversed()
}
