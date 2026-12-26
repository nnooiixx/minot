package fr.minot

import android.app.Application
import fr.minot.ai.ModelManager

class MinotApplication : Application() {
    val modelManager by lazy { ModelManager(this) }
}
