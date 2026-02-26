package com.evolvesa.scanner.ui.disk

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.evolvesa.scanner.data.repository.ScanRepository
import com.evolvesa.scanner.model.VehicleDisk
import com.evolvesa.scanner.ocr.VehicleDiskOcrProcessor
import com.google.mlkit.vision.text.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class DiskScanViewModel @Inject constructor(
    private val ocrProcessor: VehicleDiskOcrProcessor,
    private val repository: ScanRepository
) : ViewModel() {

    private val _scanState = MutableStateFlow<DiskScanState>(DiskScanState.Initial)
    val scanState: StateFlow<DiskScanState> = _scanState

    fun processOcrText(text: Text) {
        if (_scanState.value is DiskScanState.Processing) return

        viewModelScope.launch {
            _scanState.value = DiskScanState.Processing

            ocrProcessor.processTextRecognitionResult(text)
                .onSuccess { disk ->
                    Timber.i("Vehicle disk OCR success: ${disk.registrationNumber}")

                    repository.saveVehicleScan(disk)
                        .onSuccess { 
                            _scanState.value = DiskScanState.Success(disk)
                        }
                        .onFailure { e ->
                            _scanState.value = DiskScanState.Error("Save failed: ${e.message}")
                        }
                }
                .onFailure { exception ->
                    _scanState.value = DiskScanState.Error(exception.message ?: "Unknown error")
                }
        }
    }
}

sealed class DiskScanState {
    object Initial : DiskScanState()
    object Processing : DiskScanState()
    data class Success(val disk: VehicleDisk) : DiskScanState()
    data class Error(val message: String) : DiskScanState()
}
