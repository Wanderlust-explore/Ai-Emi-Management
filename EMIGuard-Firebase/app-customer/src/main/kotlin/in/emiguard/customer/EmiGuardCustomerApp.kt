package `in`.emiguard.customer

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import `in`.emiguard.core.firebase.EmulatorConfig
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class EmiGuardCustomerApp : Application() {

    @Inject lateinit var auth: Lazy<FirebaseAuth>
    @Inject lateinit var firestore: Lazy<FirebaseFirestore>
    @Inject lateinit var functions: Lazy<FirebaseFunctions>
    @Inject lateinit var storage: Lazy<FirebaseStorage>

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        if (BuildConfig.IS_DEMO_MODE) {
            Timber.i("EMIGuard Customer launched in isolated DEMO MODE (no Firebase initialized).")
            return
        }
        FirebaseApp.initializeApp(this)
        val appCheck = FirebaseAppCheck.getInstance()
        if (BuildConfig.DEBUG) {
            appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        } else {
            appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
        }
        EmulatorConfig.attachIfEnabled(
            useEmulators = BuildConfig.USE_FIREBASE_EMULATORS,
            auth = auth.get(),
            firestore = firestore.get(),
            functions = functions.get(),
            storage = storage.get()
        )
    }
}
