package ac.bivou

import android.app.Application
import java.io.File

class BivouacApp : Application() {
    val regions by lazy { Regions(File(filesDir, "regions"), BuildConfig.REGIONS_URL) }
    val planner by lazy { Planner(this, regions) }
    val navigator by lazy { Navigator(this, planner) }
}
