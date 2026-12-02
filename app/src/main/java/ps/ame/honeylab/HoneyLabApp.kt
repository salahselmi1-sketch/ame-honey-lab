package ps.ame.honeylab

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ps.ame.honeylab.data.Repository
import ps.ame.honeylab.util.AppPrefs

class HoneyLabApp : Application() {
    lateinit var repository: Repository
        private set
    lateinit var prefs: AppPrefs
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        repository = Repository(this)
        appScope.launch(Dispatchers.IO) { repository.seedIfNeeded() }
    }

    /** Re-open the database after a backup restore. */
    fun reloadRepository() { repository = Repository(this) }
}
