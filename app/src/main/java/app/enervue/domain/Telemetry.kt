package app.enervue.domain

import androidx.compose.runtime.Immutable

/** One telemetry packet. Known G1 fields are typed; any other numeric field (3-phase/hybrid loggers) lands in [extra]. */
@Immutable
data class Sample(
    val t: Long,
    val pvv: Double? = null,
    val pvi: Double? = null,
    val pvp: Double? = null,
    val ep: Double? = null,
    val iv: Double? = null,
    val ii: Double? = null,
    val iHz: Double? = null,
    val gv: Double? = null,
    val gHz: Double? = null,
    val dcv: Double? = null,
    val temp: Double? = null,
    val lifetimeKwh: Double? = null,
    /** Names of the fault flags (keys of [Faults.labels]) that are raised. */
    val faults: Set<String> = emptySet(),
    val inverterRelay: Boolean = false,
    val gridRelay: Boolean = false,
    val systemOn: Boolean = false,
    val extra: Map<String, Double> = emptyMap(),
) {
    val acPower: Double? get() = ep ?: extra["pinv_tot"]
    val pvPower: Double? get() = pvp ?: extra["tpp"]
}

object Faults {
    /** Labels exactly as the vendor dashboard shows them. */
    val labels: Map<String, String> = linkedMapOf(
        "gov" to "Grid Over Voltage",
        "guv" to "Grid Under Voltage",
        "gof" to "Grid Over Frequency",
        "guf" to "Grid Under Frequency",
        "ioc" to "Inverter Over Current",
        "dc" to "Inverter Current-Unbalance",
        "tmp" to "Over Temperature",
        "pvov" to "PV Over Voltage",
        "pvuv" to "PV Under Voltage",
        "pvoc" to "PV Over Current",
        "dcov" to "DC Over Voltage",
        "dcuv" to "DC Under Voltage",
        "ef" to "Earth Fault",
    )
}

data class LiveReading(
    val sample: Sample,
    val isOnline: Boolean,
    val lastSeenAt: Long,
    val ratingLabel: String?,
)

data class GenSummary(
    val todayKwh: Double?,
    val monthKwh: Double?,
    val totalKwh: Double?,
    val totalCuf: Double?,
    val lastPacketAt: Long?,
)

data class DayClose(val date: java.time.LocalDate, val lifetimeKwh: Double)

data class MonthlyEnergy(val year: Int, val labels: List<String>, val kwh: List<Double?>)
