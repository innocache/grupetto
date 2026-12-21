package com.spop.poverlay

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import com.spop.poverlay.antplus.AntPlusServer
import com.spop.poverlay.ble.BleServer
import com.spop.poverlay.sensor.SensorSelection
import com.spop.poverlay.sensor.interfaces.DummySensorInterface
import com.spop.poverlay.sensor.interfaces.SensorInterface
import com.spop.poverlay.sensor.selectSensorForCurrentDevice
import com.spop.poverlay.util.readPelotonPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class GrupettoApplication : Application() {
    val emulatedModel by lazy {
        val name = getSharedPreferences("developer", MODE_PRIVATE).getString("emulatedModel", null)
        com.spop.poverlay.sensor.interfaces.EmulatedModel.values().firstOrNull { it.name == name }
    }
    val configurationPreferencesName get() =
        if (emulatedModel == null) ConfigurationRepository.SharedPrefsName else "developer-preview-configuration"

    fun setEmulatedModel(model: com.spop.poverlay.sensor.interfaces.EmulatedModel?) {
        bikeCalibration.setEnabled(false)
        // The activity restarts the process so services and overlay share one immutable device selection.
        sensorInterface.bikeControl?.stop()
        bleServer.stop()
        bleServer.stopDirConOnly()
        antPlusServer.stop()
        powerMeterManager.stop()
        getSharedPreferences("developer", MODE_PRIVATE).edit().putString("emulatedModel", model?.name).commit()
    }
    // Use one detection result for both Bluetooth and every overlay instance.
    val sensorSelection by lazy { selectSensorForCurrentDevice(this) }
    val bikeServiceDiscovery by lazy { com.spop.poverlay.sensor.discovery.BikeServiceDiscovery(this) }
    lateinit var sensorInterface: SensorInterface
        private set

    internal var liveEquipment: com.spop.poverlay.sensor.interfaces.LiveEquipment? = null
        private set
    internal val equipment get() = (sensorInterface as? com.spop.poverlay.sensor.interfaces.EquipmentSensorInterface)
        ?: (sensorInterface as? com.spop.poverlay.sensor.power.ExternalPowerSensorInterface)?.bike as? com.spop.poverlay.sensor.interfaces.EquipmentSensorInterface
    val bikePlusTrainer get() = equipment?.bikeControl
    fun requestUsbAccess(automatic: Boolean = false) { equipment?.requestUsbAccess(automatic) }

    lateinit var bleServer: BleServer
        private set

    lateinit var antPlusServer: AntPlusServer
        private set
    lateinit var powerMeterManager: com.spop.poverlay.sensor.power.PowerMeterManager
        private set
    lateinit var bikeCalibration: com.spop.poverlay.calibration.BikeCalibrationManager
        private set
    val boardCalibration by lazy { com.spop.poverlay.calibration.BoardWriteController(this, bikeCalibration) }
    val grupettoCalibration by lazy { com.spop.poverlay.calibration.GrupettoCalibrationManager(this) }
    private val sensorScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    val serialNameUpgradeNotice by lazy {
        SerialNameUpgradeNotice(getSharedPreferences("upgrade-notices", MODE_PRIVATE))
    }

    override fun onCreate() {
        super.onCreate()
        // Inspect the old preferences before the activity, overlay or BLE server can
        // generate a serial. This also keeps a boot-started upgrade notice pending.
        serialNameUpgradeNotice.initialize(
            !getSharedPreferences(ConfigurationRepository.SharedPrefsName, MODE_PRIVATE)
                .getString(ConfigurationRepository.Preferences.SerialNumber.key, null).isNullOrEmpty()
        )
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        powerMeterManager = com.spop.poverlay.sensor.power.PowerMeterManager(this)
        bikeCalibration = com.spop.poverlay.calibration.BikeCalibrationManager(this, powerMeterManager.reading,
            emulatedModel == null && bikeServiceDiscovery.selectedProfile() == null &&
                sensorSelection == SensorSelection.BikeV1 && readPelotonPlatform(this) == "v1", grupettoCalibration) {
            equipment
        }
        val bike = createSensorInterface()
        liveEquipment = bike as? com.spop.poverlay.sensor.interfaces.LiveEquipment
        sensorInterface = if (emulatedModel == null) com.spop.poverlay.sensor.power.ExternalPowerSensorInterface(
            bike, powerMeterManager.reading, sensorScope, android.os.SystemClock::elapsedRealtime
        ) else bike
        bleServer = BleServer(
            this, bluetoothManager, sensorInterface,
            manualSimulationGuidance = if (sensorSelection != SensorSelection.BikePlus) {
                val preferences = getSharedPreferences(configurationPreferencesName, MODE_PRIVATE)
                com.spop.poverlay.control.ManualSimulationGuidance(
                    initiallyEnabled = preferences.getBoolean(
                        ConfigurationRepository.Preferences.ManualSimulationGuidance.key, false,
                    ),
                    initialBaseline = preferences.getInt(
                        ConfigurationRepository.Preferences.ManualSimulationBaseline.key,
                        com.spop.poverlay.control.ManualSimulationGuidance.DEFAULT_BASELINE,
                    ),
                    initiallyShowSpeed = preferences.getBoolean(
                        ConfigurationRepository.Preferences.ManualSimulationShowSpeed.key, true,
                    ),
                    initiallyUseFlatRoad = preferences.getBoolean(
                        ConfigurationRepository.Preferences.ManualSimulationUseFlatRoad.key, false,
                    ),
                    initialOfflineParameters = preferences.readOfflineSimulationParameters(),
                    initialMassKg = preferences.getInt(
                        ConfigurationRepository.Preferences.ManualSimulationMassKg.key,
                        com.spop.poverlay.control.ManualSimulationGuidance.DEFAULT_MASS_KG,
                    ),
                )
            } else null,
        )
        val trainer = bike.bikeControl.takeIf {
            sensorSelection == SensorSelection.BikePlus && !com.spop.poverlay.util.isG700CrossTrainerModel(Build.MODEL)
        }
        antPlusServer = AntPlusServer(this, sensorInterface, fitnessControl = trainer)
    }

    private fun createSensorInterface(): SensorInterface {
        emulatedModel?.let { return com.spop.poverlay.sensor.interfaces.EmulatedSensorInterface(it) }
        bikeServiceDiscovery.selectedProfile()?.let { profile ->
            return com.spop.poverlay.sensor.discovery.DiscoveredBikeSensorInterface(this, profile,
                bikeServiceDiscovery::connectionStatus)
        }
        val selection = sensorSelection
        Timber.i(
            "Device detection: model=%s platform=%s -> %s",
            Build.MODEL, readPelotonPlatform(this), selection
        )
        return com.spop.poverlay.sensor.interfaces.EquipmentSensorInterface(
            this,
            sensorScope,
            machine = when (selection) {
                SensorSelection.Tread -> org.afferfree.Machine.TREAD
                SensorSelection.BikePlus -> org.afferfree.Machine.PLUS
                else -> org.afferfree.Machine.BIKE
            },
            controlSupported = com.spop.poverlay.control.supportsBikeControl(Build.BRAND == "Peloton", readPelotonPlatform(this), Build.MODEL),
            native = selection,
            powerCalibration = grupettoCalibration
        )
    }
}
