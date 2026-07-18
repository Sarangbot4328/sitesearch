package com.majorlink.sitelink.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.majorlink.sitelink.BuildConfig
import com.majorlink.sitelink.data.LinkRepository
import com.majorlink.sitelink.model.AppUpdateInfo
import com.majorlink.sitelink.model.LinkCategory
import com.majorlink.sitelink.update.UpdateChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UiState(
    val isLoading: Boolean = true,
    val categories: List<LinkCategory> = emptyList(),
    val selectedCategoryIndex: Int = 0,
    val searchQuery: String = "",
    val error: String? = null,
    val snackbar: String? = null,
    val updateInfo: AppUpdateInfo? = null,
    val isDownloadingUpdate: Boolean = false,
    val downloadProgress: Float = 0f,
    val lastRefreshedAt: Long = 0L
) {
    val selectedCategory: LinkCategory?
        get() = categories.getOrNull(selectedCategoryIndex)

    val filteredSites
        get() = selectedCategory?.sites?.filter { site ->
            if (searchQuery.isBlank()) true
            else site.name.contains(searchQuery, ignoreCase = true) ||
                site.url.contains(searchQuery, ignoreCase = true)
        }.orEmpty()
}

class SiteLinkViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = LinkRepository()
    private val updateChecker = UpdateChecker(app.applicationContext)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var downloadedApk: File? = null

    init {
        refresh()
        checkUpdate()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val result = repository.fetchCategories()
            result.onSuccess { list ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        categories = list,
                        selectedCategoryIndex = it.selectedCategoryIndex.coerceIn(
                            0,
                            (list.size - 1).coerceAtLeast(0)
                        ),
                        lastRefreshedAt = System.currentTimeMillis(),
                        error = if (list.isEmpty()) "표시할 링크가 없습니다" else null
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "불러오기 실패"
                    )
                }
            }
        }
    }

    fun selectCategory(index: Int) {
        _state.update {
            it.copy(selectedCategoryIndex = index, searchQuery = "")
        }
    }

    fun setSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun clearSnackbar() {
        _state.update { it.copy(snackbar = null) }
    }

    fun showMessage(msg: String) {
        _state.update { it.copy(snackbar = msg) }
    }

    fun dismissUpdate() {
        _state.update { it.copy(updateInfo = null) }
    }

    private fun checkUpdate() {
        viewModelScope.launch {
            updateChecker.checkForUpdate()
                .onSuccess { info ->
                    if (info != null) {
                        _state.update { it.copy(updateInfo = info) }
                    }
                }
        }
    }

    fun downloadAndInstallUpdate() {
        val info = _state.value.updateInfo ?: return
        viewModelScope.launch {
            _state.update {
                it.copy(isDownloadingUpdate = true, downloadProgress = 0f)
            }
            val result = updateChecker.downloadApk(info.apkUrl) { p ->
                _state.update { s -> s.copy(downloadProgress = p) }
            }
            result.onSuccess { file ->
                downloadedApk = file
                _state.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        downloadProgress = 1f,
                        snackbar = "다운로드 완료 — 설치 화면을 열어주세요"
                    )
                }
                updateChecker.installApk(file)
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        snackbar = "업데이트 실패: ${e.message}"
                    )
                }
            }
        }
    }

    fun currentVersionLabel(): String =
        "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
}
