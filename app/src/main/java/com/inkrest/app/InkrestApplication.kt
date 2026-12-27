package com.inkrest.app

import android.app.Application
import android.content.Context
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.local.InkrestDatabase
import com.inkrest.app.data.model.RestorationModelManager
import com.inkrest.app.data.settings.SettingsRepository
import com.inkrest.app.engine.DocumentDiagnosisEngine
import com.inkrest.app.engine.FaithfulRecoveryPipeline
import com.inkrest.app.engine.advanced.AdvancedRestorationEngine
import com.inkrest.app.engine.ocr.MlKitTextRecognitionEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val database: InkrestDatabase by lazy {
        InkrestDatabase.getInstance(appContext)
    }

    private val pipeline: FaithfulRecoveryPipeline by lazy {
        FaithfulRecoveryPipeline()
    }

    val restorationModelManager: RestorationModelManager by lazy {
        RestorationModelManager(appContext)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
    }

    private val advancedRestorationEngine: AdvancedRestorationEngine by lazy {
        AdvancedRestorationEngine(pipeline)
    }

    val documentRepository: DocumentRepository by lazy {
        DocumentRepository(
            context = appContext,
            dao = database.documentDao(),
            pipeline = pipeline,
            diagnosisEngine = DocumentDiagnosisEngine(),
            textRecognitionEngine = MlKitTextRecognitionEngine(),
            advancedEngine = advancedRestorationEngine,
            modelManager = restorationModelManager,
        )
    }
}

class InkrestApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
