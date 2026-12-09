package io.github.holkeri.lightmeter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val dataStore: DataStore<Preferences>) : LightViewModel<Unit>() {

    val correctionThirds: StateFlow<Int> = dataStore.data
        .map { it.cameraCorrectionThirds() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LightMeterMath.DEFAULT_CAMERA_CORRECTION_THIRDS)

    val showCameraValues: StateFlow<Boolean> = dataStore.data
        .map { it.showCameraValues() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun stepCorrection(delta: Int) {
        viewModelScope.launch {
            dataStore.edit {
                it[LightMeterPreferences.CAMERA_CORRECTION_THIRDS] = (it.cameraCorrectionThirds() + delta)
                    .coerceIn(LightMeterMath.CAMERA_CORRECTION_THIRDS_RANGE)
            }
        }
    }

    fun resetCorrection() {
        viewModelScope.launch {
            dataStore.edit { it.remove(LightMeterPreferences.CAMERA_CORRECTION_THIRDS) }
        }
    }

    fun setShowCameraValues(show: Boolean) {
        viewModelScope.launch {
            dataStore.edit { it[LightMeterPreferences.SHOW_CAMERA_VALUES] = show }
        }
    }
}

class SettingsScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, SettingsViewModel>(sealedActivity) {

    override val viewModelClass: Class<SettingsViewModel>
        get() = SettingsViewModel::class.java

    override fun createViewModel() = SettingsViewModel(lightContext.dataStore)

    @Composable
    override fun Content() {
        val correctionThirds by viewModel.correctionThirds.collectAsState()
        val showCameraValues by viewModel.showCameraValues.collectAsState()
        val themeColors by LightThemeController.colors.collectAsState()

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack() },
                    ),
                    center = LightTopBarCenter.Text("Settings"),
                )
                // A grid unit's margin on the left; the right has the scroll bar's gutter.
                LightScrollView(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 1f.gridUnitsAsDp()),
                ) {
                    Column {
                        SectionLabel("Camera correction")
                        Stepper(
                            value = "${LightMeterMath.formatThirds(correctionThirds)} stops",
                            onStep = { viewModel.stepCorrection(it) },
                        )
                        if (correctionThirds != LightMeterMath.DEFAULT_CAMERA_CORRECTION_THIRDS) {
                            LightText(
                                text = "RESET TO DEFAULT",
                                variant = LightTextVariant.Button,
                                modifier = Modifier
                                    .lightClickable { viewModel.resetCorrection() }
                                    .padding(vertical = 1f.gridUnitsAsDp()),
                            )
                        }

                        SectionLabel("Diagnostics")
                        Toggle(
                            title = "Show camera values",
                            selected = showCameraValues,
                            onClick = { viewModel.setShowCameraValues(!showCameraValues) },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        LightText(
            text = text,
            variant = LightTextVariant.Superfine,
            modifier = Modifier.padding(top = 1.5f.gridUnitsAsDp(), bottom = 0.25f.gridUnitsAsDp()),
        )
    }

    @Composable
    private fun Toggle(
        title: String,
        selected: Boolean,
        onClick: () -> Unit,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .lightClickable(onClick = onClick)
                .padding(vertical = 0.75f.gridUnitsAsDp()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LightText(
                text = title,
                variant = LightTextVariant.Subheading,
                modifier = Modifier.weight(1f).padding(end = 1f.gridUnitsAsDp()),
            )
            LightIcon(icon = if (selected) LightIcons.TOGGLE_STATE_ON else LightIcons.TOGGLE_STATE_OFF)
        }
    }
}
