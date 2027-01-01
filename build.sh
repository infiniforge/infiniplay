#!/usr/bin/env sh
set -eu
cd -- "$(dirname -- "$0")"
python3 scripts/update-submodules.py
python3 scripts/check-pins.py
python3 scripts/test-source-view.py
python3 scripts/build-notices.py
PLAY_SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$PLAY_SDK" ]; then
    for PLAY_CANDIDATE in "$HOME/android-sdk" "$HOME/Android/Sdk"; do
        if [ -d "$PLAY_CANDIDATE/platforms" ]; then PLAY_SDK=$PLAY_CANDIDATE; break; fi
    done
fi
if [ -n "$PLAY_SDK" ]; then set -- "-Dandroid.home=$PLAY_SDK" "$@"; fi
if [ -n "${TERMUX_VERSION:-}" ]; then
    PLAY_AAPT2=$(command -v aapt2)
    set -- "-Pandroid.aapt2FromMavenOverride=$PLAY_AAPT2" -PtermuxNative=true "$@"
fi
python3 libraries/libinfiniselect/scripts/check-client-storage.py .
./gradlew :libinfinivault:disc-core:test :libinfinivault:vault-android:testDebugUnitTest :libinfinisound:audio-core:test :play-core:test :libinfiniselect:select-android:testDebugUnitTest assembleDebug testDebugUnitTest "$@"
if [ -n "${TERMUX_VERSION:-}" ]; then
    timeout 120 python3 scripts/test-additional-cores.py
    python3 scripts/test-nrg-import.py
    python3 scripts/test-cd-boot.py
    python3 scripts/test-cd-regions.py
    python3 scripts/test-chd-subchannels.py
    python3 scripts/test-region-host.py
    python3 scripts/test-touch-host.py
    python3 scripts/test-failed-core-load.py
    python3 scripts/test-dolphin-load-failure.py
    python3 scripts/test-runtime-timing.py
    python3 scripts/test-audio-resume.py
    python3 scripts/test-ps2-io.py
    python3 scripts/test-vulkan-host.py
    python3 scripts/test-modern-art.py --core play_ps2
    python3 scripts/test-modern-art.py --core xemu
    timeout 60 python3 scripts/test-xemu-core.py
    python3 scripts/test-modern-cores.py
    python3 scripts/test-chip8-speed.py
    python3 scripts/test-vmu-core.py
    python3 scripts/test-dreamcast-video.py
    python3 scripts/test-dreamcast-pacing.py
    python3 scripts/test-frame-stats.py
    python3 scripts/test-frame-stats-art.py
    python3 scripts/test-controller-decorations.py
    python3 scripts/validate-controller-layouts.py
    python3 scripts/test-sms-fm.py
    python3 scripts/test-lightgun-host.py
    python3 scripts/test-lightgun-cores.py
    python3 scripts/test-stereo-adapters.py
    python3 scripts/test-native-cores.py
    python3 scripts/test-profile-cores.py
fi
PLAY_APK=build/outputs/apk/debug/InfiniPlay-debug.apk
python3 scripts/verify-apk.py "$PLAY_APK"
cp "$PLAY_APK" InfiniPlay-debug.apk
