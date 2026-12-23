#!/usr/bin/env bash
# Stock API 30 image on an isolated GitHub-hosted runner; never targets a physical device.
set -euo pipefail
export ANDROID_AVD_HOME="$RUNNER_TEMP/alpha-avd"
mkdir -p "$ANDROID_AVD_HOME/alpha.avd"
sdkmanager="$(find "$ANDROID_HOME/cmdline-tools" -type f -path '*/bin/sdkmanager' | sort -V | tail -1)"
"$sdkmanager" "build-tools;34.0.0" "platform-tools" "emulator" "system-images;android-30;google_apis;x86_64" >/dev/null
sudo chmod 666 /dev/kvm
printf 'avd.ini.encoding=UTF-8\npath=%s/alpha.avd\ntarget=android-30\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/alpha.ini"
printf '%s\n' 'AvdId=alpha' 'abi.type=x86_64' 'hw.cpu.arch=x86_64' 'hw.cpu.ncore=2' 'hw.ramSize=2048' 'hw.dPad=yes' 'hw.keyboard=yes' 'hw.lcd.width=1280' 'hw.lcd.height=720' 'hw.lcd.density=160' 'hw.gpu.enabled=yes' 'hw.gpu.mode=swiftshader_indirect' 'disk.dataPartition.size=2048M' 'image.sysdir.1=system-images/android-30/google_apis/x86_64/' 'tag.id=google_apis' > "$ANDROID_AVD_HOME/alpha.avd/config.ini"
export PATH="$ANDROID_HOME/platform-tools:$PATH" ANDROID_SERIAL=emulator-5574
"$ANDROID_HOME/emulator/emulator" -avd alpha -port 5574 -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader_indirect -skin 1280x720 > "$RUNNER_TEMP/alpha-emulator.log" 2>&1 &
emu=$!; trap 'kill "$emu" || true' EXIT
for i in {1..120}; do
  kill -0 "$emu" || { tail -30 "$RUNNER_TEMP/alpha-emulator.log"; exit 1; }
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
adb shell input keyevent 82
python3 scripts/qa-alpha44-upgrade.py "$@"
