#!/usr/bin/env bash
# Build, install and launch Remember on a device.
#
# The build runs in WSL. Devices:
#   - Emulator: runs on Windows (Android Studio). Reached with the Windows adb.exe;
#     the APK path is converted with `wslpath -w`.
#   - Phone: plugged into Windows by USB (USB debugging on), reached with the Windows adb.exe.
#     Wireless debugging with the WSL adb (`adb pair IP:PORT`, then `adb connect IP:PORT`) also works.
#
# Usage: scripts/run.sh [options]
#   -t, --target auto|emulator|phone  Where to install (default: auto = emulator if one is running, else phone)
#   -s, --serial SERIAL               Use this device serial (when several devices are connected)
#   -r, --release                     Real app (release build, io.github.hamidbahreini.remember) instead of the dev app (debug, io.github.hamidbahreini.remember.dev)
#       --owner-asked                 Needed with --release on a phone: the real app holds real study data and is updated
#                                     only when its owner asks, after a backup (CLAUDE.md, "Testing on a phone")
#   -u, --uitest                      UI test app (io.github.hamidbahreini.remember.uitest): for automated tests; its data may be cleared freely
#       --fresh                       With --uitest only: clear the UI test app's data before launching it
#       --no-build                    Skip the Gradle build and install the existing APK
#       --avd NAME                    Start this Windows emulator (AVD) first if none is running (implies --target emulator)
#       --screenshot FILE             After launch, save a device screenshot (PNG) to FILE
#       --devices                     List the devices both adb servers see, then exit
#   -h, --help                        Show this help
#
# The phone: if private/phone-serial exists (one line, the serial; kept out of the repository), "phone" means that
# phone and no other. If it is not connected, the script stops instead of using another phone.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_ID="io.github.hamidbahreini.remember"

target="auto"; serial=""; release=false; uitest=false; fresh=false; build=true; avd=""; screenshot=""; only_devices=false; owner_asked=false
configured_phone=""
[[ -f "$ROOT/private/phone-serial" ]] && configured_phone="$(tr -d '[:space:]' < "$ROOT/private/phone-serial")"

die() { echo "run.sh: $*" >&2; exit 1; }
need_arg() { [[ $# -ge 2 && -n "$2" && "$2" != -* ]] || die "$1 needs a value"; }
usage() { sed -n '2,/^set -euo/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    -t|--target) need_arg "$@"; target="$2"; shift 2 ;;
    -s|--serial) need_arg "$@"; serial="$2"; shift 2 ;;
    -r|--release) release=true; shift ;;
    --owner-asked) owner_asked=true; shift ;;
    -u|--uitest) uitest=true; shift ;;
    --fresh) fresh=true; shift ;;
    --no-build) build=false; shift ;;
    --avd) need_arg "$@"; avd="$2"; shift 2 ;;
    --screenshot) need_arg "$@"; screenshot="$2"; shift 2 ;;
    --devices) only_devices=true; shift ;;
    -h|--help) usage; exit 0 ;;
    *) usage >&2; die "unknown option: $1" ;;
  esac
done
[[ "$target" =~ ^(auto|emulator|phone)$ ]] || die "--target must be auto, emulator or phone"
if [[ -n "$avd" ]]; then
  [[ "$target" == "phone" ]] && die "--avd cannot be used with --target phone"
  target="emulator"
fi

$release && $uitest && die "--release and --uitest cannot be used together"
# Only the UI test app may be cleared: the dev app holds my study data, the real app my real data.
$fresh && ! $uitest && die "--fresh is only allowed with --uitest"
if $release; then
  variant="release"; task="assembleRelease"; pkg="$APP_ID"
elif $uitest; then
  variant="uitest"; task="assembleUitest"; pkg="$APP_ID.uitest"
else
  variant="debug"; task="assembleDebug"; pkg="$APP_ID.dev"
fi
apk="$ROOT/app/build/outputs/apk/$variant/app-$variant.apk"

# --- adb binaries -----------------------------------------------------------
linux_adb() {
  local sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
  if [[ -x "$sdk/platform-tools/adb" ]]; then echo "$sdk/platform-tools/adb"
  elif command -v adb >/dev/null 2>&1; then command -v adb
  fi
  return 0
}
windows_sdk() {
  if [[ -n "${WINDOWS_ANDROID_SDK:-}" ]]; then echo "$WINDOWS_ANDROID_SDK"; return 0; fi
  local la
  la="$(cmd.exe /c 'echo %LOCALAPPDATA%' 2>/dev/null | tr -d '\r')" || true
  if [[ -n "$la" && "$la" != *%* ]]; then
    la="$(wslpath -u "$la" 2>/dev/null)" || true
    if [[ -n "$la" && -d "$la/Android/Sdk" ]]; then echo "$la/Android/Sdk"; fi
  fi
  return 0
}
windows_adb() {
  if [[ -n "${ADB_EXE:-}" ]]; then echo "$ADB_EXE"; return 0; fi
  local sdk; sdk="$(windows_sdk)"
  if [[ -n "$sdk" && -f "$sdk/platform-tools/adb.exe" ]]; then echo "$sdk/platform-tools/adb.exe"
  elif command -v adb.exe >/dev/null 2>&1; then command -v adb.exe
  fi
  return 0
}
# All "serial state" lines an adb server reports. An adb failure counts as "no devices".
device_lines() {
  [[ -n "$1" ]] || return 0
  { "$1" devices 2>/dev/null || true; } | tr -d '\r' | awk 'NR>1 && NF>=2 {print $1, $2}'
}
# Serials in "device" state. $1 = adb binary, $2 = emulator|phone
list_devices() {
  device_lines "$1" | awk -v kind="$2" '$2=="device" && ((kind=="emulator") == ($1 ~ /^emulator-/)) {print $1}'
}

LADB="$(linux_adb)"; WADB="$(windows_adb)"

show_devices() {
  echo "WSL adb (${LADB:-not found}):"
  if [[ -n "$LADB" ]]; then device_lines "$LADB" | sed 's/^/    /'; fi
  echo "Windows adb.exe (${WADB:-not found}):"
  if [[ -n "$WADB" ]]; then device_lines "$WADB" | sed 's/^/    /'; fi
  return 0
}
if $only_devices; then show_devices; exit 0; fi

# --- optionally start a Windows emulator ------------------------------------
if [[ -n "$avd" ]] && ! device_lines "$WADB" | grep -q '^emulator-'; then
  sdk="$(windows_sdk)"
  emu="$sdk/emulator/emulator.exe"
  [[ -n "$sdk" && -f "$emu" ]] || die "emulator.exe not found in the Windows Android SDK (finish the Android Studio setup, or set WINDOWS_ANDROID_SDK)"
  [[ -n "$WADB" ]] || die "Windows adb.exe not found"
  "$emu" -list-avds 2>/dev/null | tr -d '\r' | grep -qxF -- "$avd" ||
    die "unknown AVD '$avd'. Available: $("$emu" -list-avds 2>/dev/null | tr -d '\r' | tr '\n' ' ')"
  echo "Starting emulator '$avd' on Windows..."
  # In the background, without input or output: `cmd.exe /c start` does not always return while the emulator
  # runs, and it must not keep the pipe of a caller (`run.sh ... | tail`) open. The boot check below waits.
  (cd /mnt/c && cmd.exe /c start "" "$(wslpath -w "$emu")" -avd "$avd") </dev/null >/dev/null 2>&1 &
  echo "Waiting for the emulator to boot (up to 4 minutes)..."
  booted=""
  for _ in $(seq 1 120); do
    s="$(list_devices "$WADB" emulator | head -n1)"
    if [[ -n "$s" && "$("$WADB" -s "$s" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then booted="$s"; break; fi
    sleep 2
  done
  [[ -n "$booted" ]] || die "emulator '$avd' did not finish booting within 4 minutes"
  [[ -z "$serial" ]] && serial="$booted"
fi

# --- pick the device --------------------------------------------------------
ADB=""; dev=""; kind=""
choose() { # $1 = adb, $2 = emulator|phone. Sets ADB/dev/kind; returns 1 if none; dies if several (without --serial)
  [[ -n "$1" ]] || return 1
  local devs; devs="$(list_devices "$1" "$2")"
  [[ -n "$devs" ]] || return 1
  local wanted="$serial"
  [[ -z "$wanted" && "$2" == "phone" ]] && wanted="$configured_phone"
  if [[ -n "$wanted" ]]; then
    grep -qxF -- "$wanted" <<<"$devs" || return 1
    dev="$wanted"
  else
    [[ "$(wc -l <<<"$devs")" -eq 1 ]] || die "several ${2}s connected; choose one with --serial: $(tr '\n' ' ' <<<"$devs")"
    dev="$devs"
  fi
  ADB="$1"; kind="$2"
}

if [[ "$target" == "emulator" || "$target" == "auto" ]]; then choose "$WADB" emulator || true; fi
if [[ -z "$dev" && ( "$target" == "phone" || "$target" == "auto" ) ]]; then
  choose "$LADB" phone || choose "$WADB" phone || true
fi
if [[ -z "$dev" ]]; then
  echo "No usable device found (target: $target)." >&2
  [[ -n "$serial" ]] && echo "  - serial '$serial' is not among the connected devices." >&2
  [[ -z "$serial" && -n "$configured_phone" ]] && echo "  - the configured phone (private/phone-serial) is not connected; no other phone is used." >&2
  show_devices >&2
  all="$(device_lines "$LADB"; device_lines "$WADB")"
  grep -q ' unauthorized$' <<<"$all" && echo "  - A device is 'unauthorized': accept the 'Allow debugging' prompt on it." >&2
  grep -q ' offline$' <<<"$all" && echo "  - A device is 'offline': reconnect it (adb disconnect, then adb connect IP:PORT) or wait for the emulator to boot." >&2
  [[ -z "$WADB" ]] && echo "  - Windows adb.exe not found: finish the Android Studio setup on Windows (it installs the SDK)." >&2
  [[ -z "$LADB" ]] && echo "  - WSL adb not found: install platform-tools with sdkmanager." >&2
  echo "  - Emulator: start it from Android Studio > Device Manager (or use --avd NAME)." >&2
  echo "  - Phone: plug it into the computer by USB with USB debugging on, and accept the prompt on the phone." >&2
  echo "    (Or Wireless debugging: 'adb pair IP:PORT', then 'adb connect IP:PORT'.)" >&2
  exit 1
fi
if [[ "$ADB" == "$WADB" ]]; then via="Windows adb.exe"; else via="WSL adb"; fi
echo "Target: $kind $dev (via $via)  |  variant: $variant ($pkg)"

if $release && [[ "$kind" == "phone" ]] && ! $owner_asked; then
  die "the real app on a phone holds real study data: it is updated only when its owner asks, after a backup. Add --owner-asked if that is the case."
fi

# --- build ------------------------------------------------------------------
if $build; then
  [[ -f "$ROOT/gradlew" ]] || die "gradlew not found in $ROOT (generate the Gradle wrapper first)"
  (cd "$ROOT" && bash ./gradlew "$task")
fi
if $release && [[ ! -f "$apk" && -f "${apk%.apk}-unsigned.apk" ]]; then
  die "the release APK is unsigned: ~/.remember-keys/keystore.properties (or ~/.yaad-keys/) is missing or invalid (see README, Signing)"
fi
[[ -f "$apk" ]] || die "APK not found: $apk (build first)"

# --- install ----------------------------------------------------------------
if [[ "$ADB" == "$WADB" ]]; then apk_arg="$(wslpath -w "$apk")"; else apk_arg="$apk"; fi
echo "Installing $(basename "$apk")..."
if ! out="$("$ADB" -s "$dev" install -r "$apk_arg" 2>&1)"; then
  echo "$out" >&2
  if grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE" <<<"$out"; then
    echo "" >&2
    echo "The installed app has a different signature." >&2
    echo "Do NOT uninstall it before making a backup: uninstalling deletes all its data." >&2
  fi
  exit 1
fi

if $fresh; then
  "$ADB" -s "$dev" shell pm clear "$pkg" >/dev/null || die "could not clear the data of $pkg"
  sleep 1 # clearing also stops the app; starting it in the same instant sometimes loses the start
  echo "Cleared the data of $pkg"
fi

# --- launch -----------------------------------------------------------------
if ! raw="$("$ADB" -s "$dev" shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$pkg" 2>&1)"; then
  echo "$raw" >&2
  die "adb shell failed on $dev (device disconnected?)"
fi
component="$(tr -d '\r' <<<"$raw" | tail -n1)"
[[ "$component" == "$pkg"/* ]] || die "could not find a unique launcher activity of $pkg (got: ${component:-nothing})"
"$ADB" -s "$dev" shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$component" >/dev/null ||
  die "could not start $component on $dev"
echo "Launched $component"

# --- screenshot -------------------------------------------------------------
if [[ -n "$screenshot" ]]; then
  if [[ -d "$screenshot" || "$screenshot" == */ ]]; then screenshot="${screenshot%/}/remember-screen.png"; fi
  mkdir -p "$(dirname "$screenshot")"
  sleep 2
  # exec-out streams the PNG bytes unchanged (no line-ending translation) and leaves no file on the device.
  "$ADB" -s "$dev" exec-out screencap -p > "$screenshot" || die "screenshot failed"
  [[ "$(head -c 8 "$screenshot" | od -An -tx1 | tr -d ' \n')" == "89504e470d0a1a0a" ]] || die "screenshot is not a valid PNG: $screenshot"
  echo "Screenshot saved: $screenshot"
fi
