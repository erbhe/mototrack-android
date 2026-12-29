package id.mototrack.app

import android.app.Application
import id.mototrack.app.data.local.MotoTrackDatabase
import id.mototrack.app.data.preferences.AppPreferences
import id.mototrack.app.data.repository.RideRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

class MotoTrackApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: MotoTrackDatabase
        private set
    lateinit var repository: RideRepository
        private set
    lateinit var preferences: AppPreferences
        private set

    override fun onCreate() {
        super.onCreate()
        // Configure osmdroid with custom User-Agent & app-internal cache so OSM tile servers accept requests
        val osmConfig = Configuration.getInstance()
        val osmBase = File(cacheDir, "osmdroid").apply { mkdirs() }
        val osmTiles = File(osmBase, "tiles").apply { mkdirs() }
        osmConfig.userAgentValue = "$packageName/1.1.0-osm"
        osmConfig.osmdroidBasePath = osmBase
        osmConfig.osmdroidTileCache = osmTiles

        database = MotoTrackDatabase.getInstance(this)
        repository = RideRepository(database.rideDao())
        preferences = AppPreferences(this)

        // Seed 2 realistic Indonesian demo rides on first install so user can test immediately
        applicationScope.launch {
            repository.seedDemoIfEmpty()
        }
    }
}
