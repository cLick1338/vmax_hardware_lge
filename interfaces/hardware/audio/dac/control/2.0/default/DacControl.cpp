/*
 * Copyright (C) 2020 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include "DacControl.h"

#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/strings.h>
#include <cutils/properties.h>

#include <fstream>
#include <algorithm>
#include <sys/stat.h>
#include <unistd.h>

std::vector<std::string> PROPERTY_CUSTOM_FILTER_COEFFS = {
    "persist.vendor.audio.ess.customFilterCoeff0", "persist.vendor.audio.ess.customFilterCoeff1",
    "persist.vendor.audio.ess.customFilterCoeff2", "persist.vendor.audio.ess.customFilterCoeff3", "persist.vendor.audio.ess.customFilterCoeff4",
    "persist.vendor.audio.ess.customFilterCoeff5", "persist.vendor.audio.ess.customFilterCoeff6", "persist.vendor.audio.ess.customFilterCoeff7",
    "persist.vendor.audio.ess.customFilterCoeff8", "persist.vendor.audio.ess.customFilterCoeff9", "persist.vendor.audio.ess.customFilterCoeff10",
    "persist.vendor.audio.ess.customFilterCoeff11", "persist.vendor.audio.ess.customFilterCoeff12", "persist.vendor.audio.ess.customFilterCoeff13" 
};

namespace vendor {
namespace lge {
namespace hardware {
namespace audio {
namespace dac {
namespace control {
namespace V2_1 {
namespace implementation {

static constexpr int32_t MAX_BALANCE_VALUE = 0;
static constexpr int32_t MIN_BALANCE_VALUE = -12;

static std::vector<KeyValue> sound_presets = {{"Normal", "0"},
                                              {"Enhanced", "1"},
                                              {"Detailed", "2"},
                                              {"Live", "3"},
                                              {"Bass", "4"}};

static std::vector<KeyValue> digital_filters = {{"MP apodizing (LG Short)", "0"},
                                                {"LP fast (LG Sharp)", "1"},
                                                {"LP slow (LG Slow)", "2"},
                                                {"Custom", "3"},
                                                {"LP apodizing", "4"},
                                                {"MP fast", "5"},
                                                {"MP slow", "6"},
                                                {"Hybrid", "7"},
                                                {"Brick wall", "8"}};

static std::vector<KeyValue> hifi_modes = {{"Auto", "3"},
                                           {"Low impedance", "0"},
                                           {"High impedance", "1"},
                                           {"AUX/Line out", "2"}};

/*
 * Write value to path and close file. Returns false if the write failed.
 */
template <typename T>
static bool set(const std::string& path, const T& value) {
    std::ofstream file(path);
    if (!file.is_open()) {
        LOG(ERROR) << "Failed to open " << path;
        return false;
    }
    file << value;
    file.flush();
    if (file.fail()) {
        LOG(ERROR) << "Failed to write '" << value << "' to " << path;
        return false;
    }
    return true;
}

DacControl::DacControl() {
    if(access(COMMON_ES9218_PATH, F_OK) != 0) {
        LOG(ERROR) << "DacControl: No ES9218 path found, exiting...";
        return;
    }

    struct stat buffer;

    avcPath = std::string(COMMON_ES9218_PATH);
    avcPath.append(AVC_VOLUME);
    volumeLeftPath = std::string(COMMON_ES9218_PATH);
    volumeLeftPath.append(VOLUME_LEFT);
    volumeRightPath = std::string(COMMON_ES9218_PATH);
    volumeRightPath.append(VOLUME_RIGHT);
    hifiPath = std::string(COMMON_ES9218_PATH);
    hifiPath.append(HIFI_MODE);
    essFilterPath = std::string(COMMON_ES9218_PATH);
    essFilterPath.append(ESS_FILTER);
    customFilterPath = std::string(COMMON_ES9218_PATH);
    customFilterPath.append(ESS_CUSTOM_FILTER);
    statusPath = std::string(COMMON_ES9218_PATH);
    statusPath.append(OUTPUT_STATUS);

    if (!openAudioDevice())
        return;

    /* Quad DAC */
    mSupportedFeatures.push_back(Feature::QuadDAC);
    setHifiDacState(getHifiDacState());

    /* Digital Filter */
    if(stat(essFilterPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::DigitalFilter);
        FeatureStates digfilter_fstates;
        digfilter_fstates.states = hidl_vec<KeyValue> {digital_filters};
        mSupportedStates.emplace(Feature::DigitalFilter, digfilter_fstates);
        setFeatureValue(Feature::DigitalFilter, getFeatureValue(Feature::DigitalFilter));
    }

#ifdef PROPRIETARY_AUDIO_MODULE
    /* Sound Presets */
    mSupportedFeatures.push_back(Feature::SoundPreset);
    FeatureStates soundpresets_fstates;
    soundpresets_fstates.states = hidl_vec<KeyValue> {sound_presets};
    mSupportedStates.emplace(Feature::SoundPreset, soundpresets_fstates);
    setFeatureValue(Feature::SoundPreset, getFeatureValue(Feature::SoundPreset));
#endif

    /* Balance Left */
    if(stat(volumeLeftPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::BalanceLeft);
        FeatureStates balanceleft_fstates;
        balanceleft_fstates.range.max = MAX_BALANCE_VALUE;
        balanceleft_fstates.range.min = MIN_BALANCE_VALUE;
        balanceleft_fstates.range.step = 1;
        mSupportedStates.emplace(Feature::BalanceLeft, balanceleft_fstates);
        setFeatureValue(Feature::BalanceLeft, getFeatureValue(Feature::BalanceLeft));
    }

    /* Balance Right */
    if(stat(volumeRightPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::BalanceRight);
        FeatureStates balanceright_fstates;
        balanceright_fstates.range.max = MAX_BALANCE_VALUE;
        balanceright_fstates.range.min = MIN_BALANCE_VALUE;
        balanceright_fstates.range.step = 1;
        mSupportedStates.emplace(Feature::BalanceRight, balanceright_fstates);
        setFeatureValue(Feature::BalanceRight, getFeatureValue(Feature::BalanceRight));
    }

    /* AVC Volume */
    if(stat(avcPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::AVCVolume);
        writeAvcVolumeState(getFeatureValue(Feature::AVCVolume));
    }

    /* Hi-Fi Mode setting */
    if(stat(hifiPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::HifiMode);
        writeHifiModeState(getFeatureValue(Feature::HifiMode));
    }

    /* Custom ESS filter setting */
    if(stat(customFilterPath.c_str(), &buffer) == 0) {
        mSupportedFeatures.push_back(Feature::CustomFilter);
        setCustomFilterShape(getCustomFilterShape());
        setCustomFilterSymmetry(getCustomFilterSymmetry());
        int32_t coeffs[14];  // read all first: the all-zero default check must see the old set
        for(int i=0; i < 14; i++)
            coeffs[i] = getCustomFilterCoeff(i);
        for(int i=0; i < 14; i++)
            setCustomFilterCoeff(i, coeffs[i]);
    }
}

Return<void> DacControl::getSupportedFeatures(getSupportedFeatures_cb _hidl_cb) {
    
    std::vector<Feature> ret;
    for(auto entry : mSupportedFeatures) {
        ret.push_back(entry);
    }
    _hidl_cb(ret);
    
    return Void();
}

FeatureStates DacControl::getAvcVolumeStates() {
    FeatureStates states;
    
    states.range.min = -24;
    states.range.max = 0;
    states.range.step = 1;
    
    return states;
}

FeatureStates DacControl::getHifiModeStates() {
    FeatureStates states;
    
    states.states = hidl_vec<KeyValue> {hifi_modes};
    
    return states;
}

Return<void> DacControl::getSupportedFeatureValues(Feature feature, getSupportedFeatureValues_cb _hidl_cb) {
    std::map<Feature, FeatureStates>::iterator it;

    // Check for sysfs-based features; these do different things
    switch(feature) {
        case Feature::AVCVolume:
            _hidl_cb(getAvcVolumeStates());
            goto end;
        case Feature::HifiMode:
            _hidl_cb(getHifiModeStates());
            goto end;
        default:
            break;
    }
    it = mSupportedStates.find(feature);
    if (it != mSupportedStates.end()) {
        _hidl_cb(it->second);
    } else {
        LOG(ERROR) << "DacControl::getSupportedFeatureValues: tried to get values for unsupported Feature...";
    }

end:
    return Void();
}

bool DacControl::writeAvcVolumeState(int32_t value) {
    //we save it as the actual value, while the kernel requires a positive value
    bool ok = set(avcPath, (-1)*value);
    return property_set(PROPERTY_HIFI_DAC_AVC_VOLUME, std::to_string(value).c_str()) == 0 && ok;
}

bool DacControl::writeHifiModeState(int32_t value) {
    bool ok = true;
    if (value != HIFI_MODE_AUTO) {
        ok = set(hifiPath, value);
    } else {
        // The audio HAL applies Auto before each playback; keep the current mode, Normal if none yet
        int32_t applied = 0;
        std::ifstream file(hifiPath);
        if (!(file >> applied) || applied == 0)
            ok = set(hifiPath, 0);
    }
    return property_set(PROPERTY_HIFI_DAC_MODE, std::to_string(value).c_str()) == 0 && ok;
}

// Opens the primary audio device; again after the audio HAL restarted
bool DacControl::openAudioDevice() {
    mAudioDevice_V6_0 = nullptr;
    mAudioDevice_V5_0 = nullptr;
    mAudioDevicesFactory_V6_0 = ::android::hardware::audio::V6_0::IDevicesFactory::getService();
    if(mAudioDevicesFactory_V6_0 == nullptr) {
        LOG(INFO) << "mAudioDevicesFactory_V6_0 null, trying V5_0";
        mAudioDevicesFactory_V5_0 = ::android::hardware::audio::V5_0::IDevicesFactory::getService();

        if(mAudioDevicesFactory_V5_0 == nullptr) {
            LOG(ERROR) << "mAudioDevicesFactory_V5_0 null, aborting";
            return false;
        } else {
            usedVersion = AudioVersion::V5_0;
        }
    } else {
        usedVersion = AudioVersion::V6_0;
    }

    switch(usedVersion) {
        case AudioVersion::V6_0: {
                std::function<void(::android::hardware::audio::V6_0::Result,
                    const android::sp<::android::hardware::audio::V6_0::IDevice>&)> openDevice_cb_V6_0 = [this](::android::hardware::audio::V6_0::Result result,
                                                                    const android::sp<::android::hardware::audio::V6_0::IDevice>& device)
                    {
                        if(result == ::android::hardware::audio::V6_0::Result::OK) {
                            this->mAudioDevice_V6_0 = device;
                        } else {
                            LOG(INFO) << "Couldnt open primary audio device";
                        }
                    };
                mAudioDevicesFactory_V6_0->openDevice("primary", openDevice_cb_V6_0);

                if(mAudioDevice_V6_0 == nullptr) {
                    LOG(INFO) << "mAudioDevice_V6_0 null, aborting";
                    return false;
                }
            }
            break;
        case AudioVersion::V5_0: {
                std::function<void(::android::hardware::audio::V5_0::Result,
                    const android::sp<::android::hardware::audio::V5_0::IDevice>&)> openDevice_cb_V5_0 = [this](::android::hardware::audio::V5_0::Result result,
                                                                    const android::sp<::android::hardware::audio::V5_0::IDevice>& device)
                    {
                        if(result == ::android::hardware::audio::V5_0::Result::OK) {
                            this->mAudioDevice_V5_0 = device;
                        } else {
                            LOG(INFO) << "Couldnt open primary audio device";
                        }
                    };
                mAudioDevicesFactory_V5_0->openDevice("primary", openDevice_cb_V5_0);

                if(mAudioDevice_V5_0 == nullptr) {
                    LOG(INFO) << "mAudioDevice_V5_0 null, aborting";
                    return false;
                }
            }
            break;
        default: return false; // Should never reach this state
    }
    return true;
}

bool DacControl::setAudioHALParameters(KeyValue kv) {
    for (int attempt = 0; attempt < 2; attempt++) {
        switch(usedVersion) {
            case AudioVersion::V6_0:
                if (mAudioDevice_V6_0 != nullptr) {
                    std::vector<::android::hardware::audio::V6_0::ParameterValue> pv_vec = {{kv.name, kv.value}};
                    auto ret = mAudioDevice_V6_0->setParameters({},
                            hidl_vec<::android::hardware::audio::V6_0::ParameterValue> {pv_vec});
                    if (ret.isOk())
                        return ret == ::android::hardware::audio::V6_0::Result::OK;
                }
                break;
            case AudioVersion::V5_0:
                if (mAudioDevice_V5_0 != nullptr) {
                    std::vector<::android::hardware::audio::V5_0::ParameterValue> pv_vec = {{kv.name, kv.value}};
                    auto ret = mAudioDevice_V5_0->setParameters({},
                            hidl_vec<::android::hardware::audio::V5_0::ParameterValue> {pv_vec});
                    if (ret.isOk())
                        return ret == ::android::hardware::audio::V5_0::Result::OK;
                }
                break;
            default:
                return false;
        }
        LOG(WARNING) << "Audio HAL unreachable, reopening the primary device";
        if (attempt > 0 || !openAudioDevice())
            break;
    }
    return false;
}

Return<bool> DacControl::setHifiDacState(bool enable) {
    KeyValue kv;
    kv.name = DAC_COMMAND;
    kv.value = enable ? SET_DAC_ON_COMMAND : SET_DAC_OFF_COMMAND;
    return setAudioHALParameters(kv);
}

bool DacControl::setDigitalFilterState(int32_t value) {
    int filter;

    switch(value) {
        case 0: // Short = apodizing fast roll-off 2 (minimum phase)
            filter = 9;
            break;
        case 1: // Sharp = linear phase fast roll-off
            filter = 4;
            break;
        case 2: // Slow = linear phase slow roll-off
            filter = 5;
            break;
        case 3: // Custom
            filter = 3;
            break;
        case 4: // Apodizing fast roll-off 1 (ESS default, linear phase)
            filter = 8;
            break;
        case 5: // Minimum phase fast roll-off
            filter = 6;
            break;
        case 6: // Minimum phase slow roll-off
            filter = 7;
            break;
        case 7: // Hybrid fast roll-off
            filter = 10;
            break;
        case 8: // Brick wall
            filter = 11;
            break;
        default:
            LOG(ERROR) << "DacControl::setDigitalFilterState: Invalid filter " << value;
            return false;
    }
    bool ok = set(essFilterPath, filter);
    return property_set(PROPERTY_DIGITAL_FILTER, std::to_string(value).c_str()) == 0 && ok;
}

bool DacControl::setVolumeBalance(Feature direction, int32_t value) {
    switch(direction) {
        case Feature::BalanceLeft: {
            bool ok = set(volumeLeftPath, value);
            return property_set(PROPERTY_LEFT_BALANCE, std::to_string(value).c_str()) == 0 && ok;
        }
        case Feature::BalanceRight: {
            bool ok = set(volumeRightPath, value);
            return property_set(PROPERTY_RIGHT_BALANCE, std::to_string(value).c_str()) == 0 && ok;
        }
        default:
            return false;
    }
}

Return<bool> DacControl::setFeatureValue(Feature feature, int32_t value) {

    bool rc;

    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), feature) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setFeatureValue: tried to set value for unsupported Feature...";
        return false;
    }

    KeyValue kv;
    std::string property;
    switch(feature) {
        case Feature::DigitalFilter: {
            return setDigitalFilterState(value);
        }
        case Feature::SoundPreset: {
            kv.name = SET_SOUND_PRESET_COMMAND;
            property = PROPERTY_SOUND_PRESET;
            break;
        }
        case Feature::BalanceLeft:
        case Feature::BalanceRight:
            return setVolumeBalance(feature, value);
        case Feature::AVCVolume: {
            return writeAvcVolumeState(value);
        }
        case Feature::HifiMode: {
            return writeHifiModeState(value);
        }
        default:
            return false;
    }
    kv.value = std::to_string(value);

#ifdef PROPRIETARY_AUDIO_MODULE
    rc = setAudioHALParameters(kv);
#else
    rc = true;
#endif

    if(rc) {
        property_set(property.c_str(), kv.value.c_str());
        return true;
    } else {
        return false;
    }
}

Return<bool> DacControl::getHifiDacState() {
    char value[PROPERTY_VALUE_MAX];
    property_get(PROPERTY_HIFI_DAC_ENABLED, value, PROPERTY_VALUE_HIFI_DAC_DISABLED);
    return (strcmp(value, PROPERTY_VALUE_HIFI_DAC_ENABLED) == 0);
}

Return<int32_t> DacControl::getFeatureValue(Feature feature) {
    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), feature) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::getFeatureValue: tried to set value for unsupported Feature...";
        return -1;
    }

    int32_t property_default_value = 0;
    std::string property;
    char value[PROPERTY_VALUE_MAX];

    switch(feature) {
        case Feature::DigitalFilter: {
            property = PROPERTY_DIGITAL_FILTER;
            break;
        }
        case Feature::SoundPreset: {
            property = PROPERTY_SOUND_PRESET;
            break;
        }
        case Feature::BalanceLeft: {
            property = PROPERTY_LEFT_BALANCE;
            break;
        }
        case Feature::BalanceRight: {
            property = PROPERTY_RIGHT_BALANCE;
            break;
        }
        case Feature::AVCVolume: {
            property = PROPERTY_HIFI_DAC_AVC_VOLUME;
            property_default_value = AVC_VOLUME_DEFAULT;
            break;
        }
        case Feature::HifiMode: {
            property = PROPERTY_HIFI_DAC_MODE;
            property_default_value = HIFI_MODE_DEFAULT;
            break;
        }
        default:
            return false;
    }
    property_get(property.c_str(), value, std::to_string(property_default_value).c_str());
    return std::stoi(value);
}

// Custom filter implementation

// The kernel's shape enum skips 5, so panel shapes 5 and 6 are stored as 6 and 7
static int32_t customFilterShapeToKernel(int32_t shape) {
    return shape <= 4 ? shape : shape + 1;
}

Return<int32_t> DacControl::getCustomFilterShape(void) {
    int32_t value = property_get_int32(PROPERTY_CUSTOM_FILTER_SHAPE, 0);
    if (value >= 0 && value <= 4)
        return value;
    if (value == 6 || value == 7)
        return value - 1;
    return 0;  // Older builds re-added 1 on every boot and could store 8
}

Return<int32_t> DacControl::getCustomFilterSymmetry(void) {
    return property_get_int32(PROPERTY_CUSTOM_FILTER_SYMMETRY, 0);
}

// LG's stock stage 2 for the custom slot (sine symmetry); an all-zero set is silent, so it counts as unset
static const int32_t kDefaultCustomFilterCoeffs[14] = {
    0, 0, 0, 0, 0, 0, 99386, 355200, 880080, 1746102, 2801046, 3902774, 4736866, 5017414
};

// The DAC's coefficients are 24-bit signed
static int32_t clampCustomFilterCoeff(int64_t value) {
    return static_cast<int32_t>(std::clamp<int64_t>(value, -8388608, 8388607));
}

static constexpr size_t kStage1Taps = 128;
static constexpr size_t kStage1PerProp = 8;  // 8 x "-8388608," fits a 92-char property value

static std::string stage1Prop(size_t chunk) {
    return PROPERTY_CUSTOM_FILTER_STAGE1 + std::to_string(chunk);
}

// Stored custom stage 1; empty = the kernel's built-in one
static std::vector<int32_t> getStoredStage1() {
    std::vector<int32_t> taps;
    char value[PROPERTY_VALUE_MAX];
    for (size_t c = 0; c < kStage1Taps / kStage1PerProp; c++) {
        property_get(stage1Prop(c).c_str(), value, "");
        if (value[0] == '\0')
            break;
        for (const auto& tok : android::base::Split(value, ",")) {
            int32_t v;
            if (taps.size() == kStage1Taps || !android::base::ParseInt(tok, &v, -8388608, 8388607)) {
                LOG(ERROR) << "DacControl: invalid stored stage 1, using the built-in one";
                return {};
            }
            taps.push_back(v);
        }
    }
    return taps;
}

static bool storeStage1(const std::vector<int32_t>& taps) {
    bool ok = true;
    for (size_t c = 0; c < kStage1Taps / kStage1PerProp; c++) {
        std::vector<std::string> chunk;
        for (size_t i = c * kStage1PerProp; i < std::min(taps.size(), (c + 1) * kStage1PerProp); i++)
            chunk.push_back(std::to_string(taps[i]));
        ok &= property_set(stage1Prop(c).c_str(), android::base::Join(chunk, ",").c_str()) == 0;
    }
    return ok;
}

Return<int32_t> DacControl::getCustomFilterCoeff(int32_t coeffIndex) {
    bool allZero = true;
    for (const auto& prop : PROPERTY_CUSTOM_FILTER_COEFFS)
        allZero &= property_get_int32(prop.c_str(), 0) == 0;
    if (allZero)
        return kDefaultCustomFilterCoeffs[coeffIndex];
    return clampCustomFilterCoeff(property_get_int32(PROPERTY_CUSTOM_FILTER_COEFFS.at(coeffIndex).c_str(), 0));
}

std::string DacControl::parseUpdatedCustomFilterData() {
    std::string filter_data;

    /*
    * Let's build the actual string with the custom filter's shape, symmetry and 14 Stage 2 coefficients
    *
    */
    filter_data.append(std::to_string(customFilterShapeToKernel(getCustomFilterShape()))).append(",");
    filter_data.append(std::to_string(getCustomFilterSymmetry())).append(",");
    for (int i = 0; i < 14; i++) {
        filter_data.append(std::to_string(getCustomFilterCoeff(i)));
        if(i < 13) /* Last element doesn't need to have a comma appended after it */
            filter_data.append(",");
    }
    for (int32_t tap : getStoredStage1())  // none = the kernel restores its built-in stage 1
        filter_data.append(",").append(std::to_string(tap));

    return filter_data;
}

Return<bool> DacControl::setCustomFilterShape(int32_t shape) {
    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), Feature::CustomFilter) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setCustomFilterShape: tried to set custom filter control on unsupported device";
        return false;
    }

    if (shape < 0 || shape > 6) {
        LOG(ERROR) << "DacControl::setCustomFilterShape: invalid shape " << shape;
        return false;
    }

    int rc = property_set(PROPERTY_CUSTOM_FILTER_SHAPE,
                          std::to_string(customFilterShapeToKernel(shape)).c_str());
    if (rc) {
        LOG(ERROR) << "DacControl::setCustomFilterShape: failed to set property " << PROPERTY_CUSTOM_FILTER_SHAPE << " with error " << rc;
        return false;
    }
    set(customFilterPath, parseUpdatedCustomFilterData());
    return true;
}

Return<bool> DacControl::setCustomFilterSymmetry(int symmetry) {
    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), Feature::CustomFilter) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setCustomFilterSymmetry: tried to set custom filter control on unsupported device";
        return false;
    }

    int rc = property_set(PROPERTY_CUSTOM_FILTER_SYMMETRY, std::to_string(symmetry).c_str());
    if (rc) {
        LOG(ERROR) << "DacControl::setCustomFilterSymmetry: failed to set property " << PROPERTY_CUSTOM_FILTER_SYMMETRY << " with error " << rc;
        return false;
    }
    set(customFilterPath, parseUpdatedCustomFilterData());
    return true;
}

Return<bool> DacControl::setCustomFilterCoeff(int coeffIndex, int value) {
    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), Feature::CustomFilter) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setCustomFilterCoeff: tried to set custom filter control on unsupported device";
        return false;
    }

    int rc = property_set(PROPERTY_CUSTOM_FILTER_COEFFS.at(coeffIndex).c_str(),
                          std::to_string(clampCustomFilterCoeff(value)).c_str());
    if (rc) {
        LOG(ERROR) << "DacControl::setCustomFilterCoeff: failed to set property " << PROPERTY_CUSTOM_FILTER_COEFFS.at(coeffIndex) << " with error " << rc;
        return false;
    }
    set(customFilterPath, parseUpdatedCustomFilterData());
    return true;
}

Return<bool> DacControl::resetCustomFilterCoeffs() {
    int rc;

    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), Feature::CustomFilter) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setCustomFilterCoeff: tried to set custom filter control on unsupported device";
        return false;
    }

    property_set(PROPERTY_CUSTOM_FILTER_SYMMETRY, "0");  // the stock set is sine-symmetric
    storeStage1({});
    for (int i = 0; i < 14; i++) {
        rc = property_set(PROPERTY_CUSTOM_FILTER_COEFFS.at(i).c_str(),
                          std::to_string(kDefaultCustomFilterCoeffs[i]).c_str());
        if(rc) {
            LOG(ERROR) << "DacControl::resetCustomFilterCoeff: failed to set property " << PROPERTY_CUSTOM_FILTER_COEFFS.at(i) << " with error " << rc;
            return false;
        }
    }
    set(customFilterPath, parseUpdatedCustomFilterData());

    return true;
}

Return<bool> DacControl::setCustomFilter(int32_t symmetry, const hidl_vec<int32_t>& stage1,
                                         const hidl_vec<int32_t>& stage2) {
    if(std::find(mSupportedFeatures.begin(), mSupportedFeatures.end(), Feature::CustomFilter) == mSupportedFeatures.end()) {
        LOG(ERROR) << "DacControl::setCustomFilter: tried to set custom filter control on unsupported device";
        return false;
    }

    auto inRange = [](int32_t v) { return v >= -8388608 && v <= 8388607; };
    auto allZero = [](const hidl_vec<int32_t>& v) {
        return std::all_of(v.begin(), v.end(), [](int32_t x) { return x == 0; });
    };
    if ((symmetry != 0 && symmetry != 1) || stage2.size() != 14 || stage1.size() > kStage1Taps ||
            !std::all_of(stage1.begin(), stage1.end(), inRange) ||
            !std::all_of(stage2.begin(), stage2.end(), inRange) ||
            allZero(stage2) || (stage1.size() > 0 && allZero(stage1))) {
        LOG(ERROR) << "DacControl::setCustomFilter: invalid filter";
        return false;
    }

    bool ok = property_set(PROPERTY_CUSTOM_FILTER_SYMMETRY, std::to_string(symmetry).c_str()) == 0;
    for (size_t i = 0; i < 14; i++)
        ok &= property_set(PROPERTY_CUSTOM_FILTER_COEFFS.at(i).c_str(), std::to_string(stage2[i]).c_str()) == 0;
    ok &= storeStage1(std::vector<int32_t>(stage1.begin(), stage1.end()));
    if (!ok)
        LOG(ERROR) << "DacControl::setCustomFilter: failed to store the filter";

    return set(customFilterPath, parseUpdatedCustomFilterData()) && ok;  // one write programs both stages
}

Return<void> DacControl::getCustomFilter(getCustomFilter_cb _hidl_cb) {
    std::vector<int32_t> values;  // shape, symmetry, 14 stage 2, 128 stage 1
    std::ifstream file(customFilterPath);
    std::string line;
    if (file.is_open() && std::getline(file, line)) {
        for (const auto& tok : android::base::Split(android::base::Trim(line), ",")) {
            int32_t v;
            if (!android::base::ParseInt(tok, &v)) {
                values.clear();
                break;
            }
            values.push_back(v);
        }
    }
    if (values.size() != 16 + kStage1Taps) {
        LOG(ERROR) << "DacControl::getCustomFilter: unreadable driver state";
        _hidl_cb(false, 0, hidl_vec<int32_t>(), hidl_vec<int32_t>());
        return Void();
    }
    hidl_vec<int32_t> stage2 = std::vector<int32_t>(values.begin() + 2, values.begin() + 16);
    hidl_vec<int32_t> stage1 = std::vector<int32_t>(values.begin() + 16, values.end());
    _hidl_cb(true, values[1], stage1, stage2);
    return Void();
}

// Output status, from the driver's key=value status file

static DacState parseDacState(const std::string& value) {
    if (value == "BYPASS") return DacState::BYPASS;
    if (value == "HIFI" || value == "ACTIVE") return DacState::HIFI;
    if (value == "IDLE") return DacState::IDLE;
    return DacState::OFF;
}

Return<void> DacControl::getOutputStatus(getOutputStatus_cb _hidl_cb) {
    OutputStatus status = {};
    status.state = DacState::OFF;
    status.hifiMode = -1;

    std::ifstream file(statusPath);
    if (!file.is_open()) {
        _hidl_cb(false, status);
        return Void();
    }

    std::string line;
    while (std::getline(file, line)) {
        size_t sep = line.find('=');
        if (sep == std::string::npos)
            continue;
        std::string key = line.substr(0, sep);
        std::string value = line.substr(sep + 1);
        int32_t headsetType;

        if (key == "state")
            status.state = parseDacState(value);
        else if (key == "rate")
            android::base::ParseUint(value, &status.sampleRate);
        else if (key == "bits")
            android::base::ParseUint(value, &status.bitDepth);
        else if (key == "dop")
            android::base::ParseUint(value, &status.dop);
        else if (key == "osf_bypass")
            status.osfBypass = value == "1";
        else if (key == "headset_type" && android::base::ParseInt(value, &headsetType, 1, 3))
            status.hifiMode = headsetType - 1;  // Kernel headset type is Hi-Fi mode + 1
        else if (key == "zl")
            android::base::ParseUint(value, &status.impedanceLeft);
        else if (key == "zr")
            android::base::ParseUint(value, &status.impedanceRight);
        else if (key == "chip" && value != "unknown")
            status.chip = value;
    }

    _hidl_cb(true, status);
    return Void();
}

}  // namespace implementation
}  // namespace V2_1
}  // namespace control
}  // namespace dac
}  // namespace audio
}  // namespace hardware
}  // namespace lge
}  // namespace vendor
