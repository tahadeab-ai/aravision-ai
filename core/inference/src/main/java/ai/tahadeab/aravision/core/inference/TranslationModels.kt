package ai.tahadeab.aravision.core.inference

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import kotlinx.coroutines.tasks.await

/** English is the pivot language. Only non-English packs are downloaded separately. */
object TranslationModels {
    val codes = TranslationSupport.supportedCodes.filterNot { it == "en" }

    private fun model(code: String): TranslateRemoteModel {
        require(code in codes)
        return TranslateRemoteModel.Builder(code).build()
    }

    suspend fun installed(): Set<String> {
        val installed = RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await()
        return codes.filterTo(mutableSetOf()) { model(it) in installed }
    }

    suspend fun download(code: String, wifiOnly: Boolean) {
        val conditions = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
        RemoteModelManager.getInstance().download(model(code), conditions).await()
    }

    suspend fun delete(code: String) {
        RemoteModelManager.getInstance().deleteDownloadedModel(model(code)).await()
    }
}
