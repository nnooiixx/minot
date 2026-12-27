package fr.minot.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.BuildConfig
import fr.minot.ai.AiModel
import fr.minot.ai.ModelDownloader
import fr.minot.update.AppRelease
import fr.minot.update.AppUpdateInstaller
import fr.minot.update.AppUpdateRepository
import fr.minot.update.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

enum class UpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    NO_RELEASE,
    ERROR,
    DOWNLOADING,
}

data class AppUpdateUiState(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val currentVersion: String,
    val release: AppRelease? = null,
    val progress: Int = 0,
    val error: String? = null,
    val showDialog: Boolean = false,
)

class AppUpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val repository = AppUpdateRepository()
    private val installer = AppUpdateInstaller(application)
    private val downloader = ModelDownloader()
    private val preferences = application.getSharedPreferences("minot_updates", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(AppUpdateUiState(currentVersion = BuildConfig.VERSION_NAME))
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    val state = mutableState.asStateFlow()

    init {
        checkForUpdate()
        viewModelScope.launch {
            while (true) {
                delay(CHECK_INTERVAL_MS)
                checkForUpdate()
            }
        }
    }

    fun checkNow() {
        checkForUpdate(manual = true)
    }

    fun dismiss() {
        if (mutableState.value.status == UpdateStatus.DOWNLOADING) {
            cancelDownload()
            return
        }
        if (mutableState.value.status == UpdateStatus.AVAILABLE) {
            mutableState.value.release?.tagName?.let { tag ->
                preferences.edit { putString(KEY_DISMISSED_VERSION, tag) }
            }
        }
        mutableState.update { it.copy(showDialog = false) }
    }

    fun startUpdate() {
        val release = mutableState.value.release ?: return
        val asset = release.asset
        if (asset == null || asset.sha256 == null || asset.downloadUrl.isBlank() || asset.sizeBytes <= 0L) {
            openRelease(release)
            return
        }
        if (!installer.canRequestInstall()) {
            installer.openInstallSettings()
            mutableState.update {
                it.copy(error = "Autorise l’installation d’applications inconnues pour Minot, puis reviens dans l’application.")
            }
            return
        }
        if (downloadJob?.isActive == true) {
            return
        }
        val job = viewModelScope.launch {
            mutableState.update {
                it.copy(
                    status = UpdateStatus.DOWNLOADING,
                    progress = 0,
                    error = null,
                    showDialog = true,
                )
            }
            try {
                val safeTag = release.tagName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val destination = File(app.cacheDir, "updates/minot-$safeTag.apk")
                val model = AiModel(
                    id = "app-update-$safeTag",
                    name = "Minot ${release.tagName}",
                    fileName = destination.name,
                    url = asset.downloadUrl,
                    sizeBytes = asset.sizeBytes,
                    sha256 = asset.sha256,
                    description = "Mise à jour Minot",
                )
                downloader.download(model, destination) { progress ->
                    mutableState.update {
                        it.copy(progress = progress.percent)
                    }
                }
                installer.install(destination)
                // Une bêta ne remplace pas cette version : inutile de la reproposer à chaque ouverture.
                if (release.beta) preferences.edit { putString(KEY_DISMISSED_VERSION, release.tagName) }
                mutableState.update {
                    it.copy(
                        status = UpdateStatus.AVAILABLE,
                        progress = 100,
                        showDialog = false,
                    )
                }
            } catch (error: CancellationException) {
                mutableState.update {
                    it.copy(status = UpdateStatus.AVAILABLE, error = null, showDialog = true)
                }
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        status = UpdateStatus.AVAILABLE,
                        error = error.message ?: "Téléchargement de la mise à jour impossible",
                        showDialog = true,
                    )
                }
            }
        }
        downloadJob = job
        job.invokeOnCompletion {
            if (downloadJob === job) {
                downloadJob = null
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    private fun checkForUpdate(manual: Boolean = false) {
        if (checkJob?.isActive == true || downloadJob?.isActive == true) {
            return
        }
        val job = viewModelScope.launch {
            mutableState.update {
                it.copy(
                    status = UpdateStatus.CHECKING,
                    error = null,
                    showDialog = manual,
                )
            }
            try {
                val release = repository.latestRelease((app as fr.minot.MinotApplication).settings.options.value.betas)
                if (release == null) {
                    mutableState.update {
                        it.copy(
                            status = UpdateStatus.NO_RELEASE,
                            release = null,
                            showDialog = manual,
                        )
                    }
                    return@launch
                }
                if (VersionComparator.parse(release.tagName) == null) {
                    throw IOException("Le tag de la release GitHub est invalide")
                }
                if (VersionComparator.isNewer(release.tagName, BuildConfig.VERSION_NAME)) {
                    val dismissed = preferences.getString(KEY_DISMISSED_VERSION, null)
                    mutableState.update {
                        it.copy(
                            status = UpdateStatus.AVAILABLE,
                            release = release,
                            progress = 0,
                            error = null,
                            showDialog = manual || dismissed != release.tagName,
                        )
                    }
                } else {
                    mutableState.update {
                        it.copy(
                            status = UpdateStatus.UP_TO_DATE,
                            release = release,
                            error = null,
                            showDialog = manual,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        status = UpdateStatus.ERROR,
                        error = error.message ?: "Impossible de contacter GitHub",
                        showDialog = manual,
                    )
                }
            }
        }
        checkJob = job
        job.invokeOnCompletion {
            if (checkJob === job) {
                checkJob = null
            }
        }
    }

    private fun openRelease(release: AppRelease) {
        try {
            installer.openRelease(release.htmlUrl)
            dismiss()
        } catch (error: Exception) {
            mutableState.update {
                it.copy(error = error.message ?: "Impossible d’ouvrir la release GitHub")
            }
        }
    }

    companion object {
        private const val KEY_DISMISSED_VERSION = "dismissed_version"
        private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1_000L
    }
}
