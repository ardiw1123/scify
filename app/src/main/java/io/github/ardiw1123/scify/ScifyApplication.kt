package io.github.ardiw1123.scify

import android.app.Application
import android.content.Context
import androidx.annotation.VisibleForTesting
import io.github.ardiw1123.scify.di.ScifyAppContainer

class ScifyApplication : Application() {

    private var overriddenContainer: ScifyAppContainer? = null
    private val defaultContainer: ScifyAppContainer by lazy {
        ScifyAppContainer(applicationContext)
    }

    var container: ScifyAppContainer
        get() = overriddenContainer ?: defaultContainer
        set(value) {
            overriddenContainer = value
        }

    @VisibleForTesting
    fun overrideContainerForTest(testContainer: ScifyAppContainer) {
        overriddenContainer = testContainer
    }

    @VisibleForTesting
    fun resetContainerForTest() {
        overriddenContainer = null
    }

    companion object {
        fun from(context: Context): ScifyApplication {
            return context.applicationContext as ScifyApplication
        }
    }
}
