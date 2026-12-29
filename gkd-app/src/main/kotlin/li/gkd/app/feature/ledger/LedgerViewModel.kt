package li.gkd.app.feature.ledger

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import li.gkd.app.ledger.LedgerConfig
import li.gkd.app.ledger.LedgerRecord
import li.gkd.app.ledger.LedgerStore
import li.gkd.app.ui.share.BaseViewModel
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LedgerUiState(
    val date: LocalDate = LocalDate.now(),
    val records: List<LedgerRecord> = emptyList(),
    val text: String = "",
    val total: String = "0",
    val donorCount: Int = 0,
    val file: File? = null,
    val config: LedgerConfig = LedgerConfig.Default,
    val rangeMode: Boolean = false,
    val rangeStartText: String = "2026-11-30 20:00",
    val rangeEndText: String = "2026-12-01 19:00",
    val rangeText: String = "",
    val rangeRecords: List<LedgerRecord> = emptyList(),
    val rangeTotal: String = "0",
    val rangeDonorCount: Int = 0,
    val rangeFile: File? = null,
    val rangeLoading: Boolean = false,
    val rangeError: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val pendingRecords: List<LedgerRecord> = emptyList(),
    val pendingLoading: Boolean = false,
)

class LedgerVm : BaseViewModel() {
    private val _state = MutableStateFlow(LedgerUiState(config = LedgerStore.config()))
    val state: StateFlow<LedgerUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var rangeJob: Job? = null

    private val rangeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    init {
        scope.launch {
            LedgerStore.revision.collect {
                if (_state.value.rangeMode) loadRange() else load()
            }
        }
    }

    fun setDate(date: LocalDate) {
        _state.update { it.copy(date = date) }
        load()
    }

    fun setRangeMode(enabled: Boolean) {
        _state.update { it.copy(rangeMode = enabled) }
        if (enabled) loadRange()
    }

    fun setRangeStart(value: String) {
        rangeJob?.cancel()
        _state.update {
            it.copy(
                rangeStartText = value,
                rangeRecords = emptyList(),
                rangeText = "",
                rangeTotal = "0",
                rangeDonorCount = 0,
                rangeFile = null,
                rangeLoading = false,
                rangeError = null,
            )
        }
    }

    fun setRangeEnd(value: String) {
        rangeJob?.cancel()
        _state.update {
            it.copy(
                rangeEndText = value,
                rangeRecords = emptyList(),
                rangeText = "",
                rangeTotal = "0",
                rangeDonorCount = 0,
                rangeFile = null,
                rangeLoading = false,
                rangeError = null,
            )
        }
    }

    fun loadRange() {
        rangeJob?.cancel()
        val startText = _state.value.rangeStartText.trim()
        val endText = _state.value.rangeEndText.trim()
        val start: LocalDateTime
        val end: LocalDateTime
        try {
            start = LocalDateTime.parse(startText, rangeFormatter)
            end = LocalDateTime.parse(endText, rangeFormatter)
        } catch (_: Exception) {
            _state.update { it.copy(rangeError = "请输入有效时间，格式：yyyy-MM-dd HH:mm", rangeLoading = false) }
            return
        }
        if (!start.isBefore(end)) {
            _state.update { it.copy(rangeError = "开始时间必须早于结束时间", rangeLoading = false) }
            return
        }
        val zone = ZoneId.systemDefault()
        val startMillis = start.atZone(zone).toInstant().toEpochMilli()
        val endMillis = end.atZone(zone).toInstant().toEpochMilli()
        val config = LedgerStore.config()
        rangeJob = scope.launch {
            _state.update { it.copy(rangeLoading = true, rangeError = null, rangeFile = null) }
            try {
                val day = LedgerStore.snapshotRange(startMillis, endMillis, config)
                ensureActive()
                if (_state.value.rangeStartText.trim() != startText ||
                    _state.value.rangeEndText.trim() != endText || !_state.value.rangeMode
                ) return@launch
                val file = runCatching {
                    LedgerStore.writeRangeFile(startMillis, endMillis, day)
                }.getOrElse { error ->
                    if (_state.value.rangeStartText.trim() != startText ||
                        _state.value.rangeEndText.trim() != endText || !_state.value.rangeMode
                    ) return@launch
                    _state.update {
                        it.copy(
                            rangeRecords = day.records,
                            rangeText = day.text,
                            rangeTotal = day.total,
                            rangeDonorCount = day.donorCount,
                            rangeLoading = false,
                            rangeError = error.message ?: "区间文件保存失败",
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        rangeRecords = day.records,
                        rangeText = day.text,
                        rangeTotal = day.total,
                        rangeDonorCount = day.donorCount,
                        rangeFile = file,
                        rangeLoading = false,
                        rangeError = day.error,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                if (_state.value.rangeStartText.trim() != startText ||
                    _state.value.rangeEndText.trim() != endText || !_state.value.rangeMode
                ) return@launch
                _state.update {
                    it.copy(rangeLoading = false, rangeError = error.message ?: "区间统计失败")
                }
            }
        }
    }

    fun load() {
        loadJob?.cancel()
        val date = _state.value.date
        loadJob = scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val config = LedgerStore.config()
            try {
                val day = LedgerStore.snapshot(date, config)
                val pending = LedgerStore.pendingRecords()
                ensureActive()
                if (_state.value.date != date) return@launch
                _state.update {
                    it.copy(
                        records = day.records,
                        text = day.text,
                        total = day.total,
                        donorCount = day.groups.size,
                        file = day.file,
                        config = config,
                        loading = false,
                        error = day.error,
                        pendingRecords = pending,
                        pendingLoading = false,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                if (_state.value.date != date) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun confirmPending(id: Long) {
        scope.launch {
            try {
                if (!LedgerStore.confirmPending(id)) {
                    _state.update { it.copy(error = "待确认记录已不存在") }
                }
                load()
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "确认入账失败") }
            }
        }
    }

    fun updateEditableFields(id: Long, sender: String, remarkRaw: String) {
        scope.launch {
            try {
                val updated = LedgerStore.updateEditableFields(id, sender, remarkRaw)
                if (!updated) {
                    _state.update { it.copy(error = "记录已不存在") }
                    return@launch
                }
                if (_state.value.rangeMode) loadRange() else load()
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "保存记录失败") }
            }
        }
    }

    fun delete(id: Long) {
        scope.launch {
            runCatching { LedgerStore.delete(id) }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "删除失败") }
                }
            load()
        }
    }

    fun saveConfig(config: LedgerConfig) {
        scope.launch {
            try {
                LedgerStore.saveConfig(config)
                _state.update { it.copy(config = config, error = null) }
                if (_state.value.rangeMode) loadRange() else load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "保存模板失败") }
            }
        }
    }
}
