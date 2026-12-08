#!/usr/bin/env bash
# Drive the app's UI on a device from WSL: look at the screen, tap, type, change language and theme.
# Used to verify features on the emulator and on my phone (CLAUDE.md, "Testing on my phone").
#
# Usage: scripts/ui.sh [-s SERIAL | -t emulator|phone] COMMAND [ARGS]
#   state                 Is the screen on and unlocked? (exit 1 if not; never tries to unlock)
#   focus                 Which window has the input focus
#
# Every command that looks at the screen or touches it (shot, dump, has, wait, tap, tapxy, type, clear,
# key, swipe) refuses to run unless a Remember app is in front, so it never reads or touches anything else.
#   shot FILE             Save a screenshot (PNG) to FILE
#   dump                  List what is on screen: "x y  text" for every text and content description
#   has TEXT              Exit 0 if TEXT is on screen (part of a text or content description)
#   wait TEXT [SECONDS]   Wait until TEXT is on screen (default 10 s); exit 1 if it never appears
#   tap TEXT [N]          Tap the centre of the N-th (default first) element showing TEXT
#                         TEXT matches as a part; write =TEXT for an exact match (also in has and wait)
#   tapxy X Y             Tap at pixel X Y
#   hold TEXT [N]         Long-press the N-th element showing TEXT (for example to start selecting in Browse)
#   type TEXT             Type TEXT into the focused field (ASCII only; a limit of `adb shell input`)
#   clear [N]             Delete N characters (default 40) from the end of the focused field
#   key NAME              Press a key: back, home, enter, or any Android KEYCODE name
#   swipe up|down         Scroll the screen by about half its height
#   swipe left|right [Y]  Scroll a row sideways (at height Y, default the middle), e.g. a row of chips
#   night get|yes|no|auto Read or set the system dark theme (put it back after a test!)
#   lang PKG en|fa        Set the app language of package PKG
#   start PKG [ACTIVITY]  Force-stop PKG and open its launcher activity (or ACTIVITY, with extras after it)
#   packages              Which Remember apps (and the old Yaad apps) are installed, with their versions
#   jobs PKG              The background jobs of the Remember app PKG (daily backup, upload to Drive): what each
#                         waits for. Only that app's own jobs: Android's full report lists every app's.
#   session start|end     Start of an on-device session: remember Do Not Disturb, media volume and dark
#                         theme, then turn Do Not Disturb on (no notifications pop up while I test).
#                         Start refuses unless the home screen or the UI test app is in front.
#                         End: put all three back as they were (and the network, if "net off" is still on).
#                         Run both in every session on my phone.
#   net get               Airplane mode, Wi-Fi, "Wi-Fi in airplane mode" and Bluetooth, as they are now
#   net off wifi|airplane|all [MINUTES]
#                         Take the phone offline for a test: Wi-Fi off, airplane mode on, or both. First it saves
#                         airplane mode, Wi-Fi and Android's memory of "Wi-Fi in airplane mode", and starts a timer on
#                         the phone that puts them back after MINUTES (default 3, at most 10); only when that timer
#                         runs does it go offline. A cut-off session never leaves the phone offline. Never turn
#                         airplane mode or Wi-Fi off any other way.
#   net back              Put the network back now (and stop the timer)
#
# The serial can also come from the environment variable UI_SERIAL. With -t phone, private/phone-serial (one line, kept
# out of the repository) names the phone: that one and no other, even when another phone is connected too.
# UI_SESSION_MINUTES: after this long (default 60) a session that was not ended puts Do Not Disturb, volume and dark
# theme back by itself (a timer on the phone), so a lost connection never leaves Do Not Disturb on. Ending the
# session stops the timer; "session start" again during a long session starts it anew.
# UI_ALLOW_PICKER=1: the system file picker counts as in front too, but only to finish a picker that a Remember app
# opened (for example tapping "Save" for a backup); never to browse the phone's files.
# UI_WAIT_FRONT=SECONDS: wait up to that long for a Remember app to be in front again before giving up.
# UI_PACKAGE=PKG: only PKG counts as "a Remember app in front" (automated tests: io.github.hamidbahreini.remember.uitest).
# Only the UI test app (io.github.hamidbahreini.remember.uitest) should be driven by automated tests.
set -euo pipefail

die() { echo "ui.sh: $*" >&2; exit 1; }

ADB="${ADB_EXE:-}"
if [[ -z "$ADB" ]]; then
  la="$(cmd.exe /c 'echo %LOCALAPPDATA%' 2>/dev/null | tr -d '\r')" || true
  [[ -n "$la" && "$la" != *%* ]] && ADB="$(wslpath -u "$la")/Android/Sdk/platform-tools/adb.exe"
fi
[[ -n "$ADB" && -f "$ADB" ]] || die "Windows adb.exe not found (set ADB_EXE)"

serial="${UI_SERIAL:-}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    -s) serial="$2"; shift 2 ;;
    -t)
      devices="$("$ADB" devices | tr -d '\r' | awk 'NR>1 && $2=="device" {print $1}')"
      if [[ "$2" == "emulator" ]]; then serial="$(grep '^emulator-' <<<"$devices" | head -n1 || true)"
      elif [[ "$2" == "phone" ]]; then
        config="$(dirname "${BASH_SOURCE[0]}")/../private/phone-serial"
        configured=""
        [[ -f "$config" ]] && configured="$(tr -d '[:space:]' < "$config")"
        phones="$(grep -v '^emulator-' <<<"$devices" || true)"
        if [[ -n "$configured" ]]; then
          grep -qxF -- "$configured" <<<"$phones" || die "the configured phone (private/phone-serial) is not connected; no other phone is used"
          serial="$configured"
        else
          [[ "$(grep -c . <<<"$phones")" -le 1 ]] || die "several phones are connected; use -s SERIAL or private/phone-serial"
          serial="$(head -n1 <<<"$phones")"
        fi
      else die "-t must be emulator or phone"; fi
      [[ -n "$serial" ]] || die "no $2 is connected"
      shift 2 ;;
    *) break ;;
  esac
done
[[ -n "$serial" ]] || die "which device? use -s SERIAL, -t emulator|phone, or set UI_SERIAL"
[[ $# -ge 1 ]] || die "no command (see the top of this file)"

adb() { "$ADB" -s "$serial" "$@"; }
sh() { adb shell "$@" | tr -d '\r'; }

# Prints one line per visible element: "x y<TAB>text". x y is the centre of the element.
dump() {
  sh uiautomator dump /sdcard/remember-ui.xml >/dev/null 2>&1 || true
  adb exec-out cat /sdcard/remember-ui.xml | python3 -c '
import re, sys, html
data = sys.stdin.buffer.read().decode("utf-8", "replace")
for node in re.findall(r"<node [^>]*>", data):
    bounds = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", node)
    if not bounds: continue
    x1, y1, x2, y2 = map(int, bounds.groups())
    for attribute in ("text", "content-desc"):
        value = re.search(attribute + r"=\"([^\"]*)\"", node)
        if value and value.group(1):
            print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}\t{html.unescape(value.group(1))}")
'
}

# The centre of the N-th element whose text contains $1 (or equals it, if $1 starts with "="); empty if there is none.
find() {
  dump | awk -F'\t' -v want="$1" -v n="${2:-1}" '
    BEGIN { exact = substr(want, 1, 1) == "="; if (exact) want = substr(want, 2) }
    (exact ? $2 == want : index($2, want)) { if (++count == n) { print $1; exit } }'
}

# What has the input focus: a window of a Remember app, or something else (another app, the notification shade)?
focus() { sh dumpsys window | awk -F'mCurrentFocus=' '/mCurrentFocus=/ {print $2; exit}' || true; }

# The package that owns the focused window. A drop-down menu is a window of its own, titled in the app's language
# ("Pop-Up Window", "پنجره بالاپر") instead of with the app's name, so its owner is looked up.
focus_package() {
  local id
  id="$(focus | grep -oE '^Window\{[0-9a-f]+' || true)"
  [[ -n "$id" ]] || return 0
  sh dumpsys window windows | awk -v id="$id" '
    /Window #/ { found = index($0, id) > 0; next }
    found && /package=/ { match($0, /package=[^ ]+/); print substr($0, RSTART + 8, RLENGTH - 8); exit }' || true
}

# Looking at the screen and touching it are only allowed while a Remember app is in front. This keeps the
# script out of whatever else is on my phone (other apps, notifications), and out of my way while I use it.
# With UI_WAIT_FRONT=SECONDS it first waits that long for a Remember app to come back to the front by itself
# (for example after I glanced at a notification); it never brings the app forward on its own.
# With UI_PACKAGE=PKG only that app counts (automated tests set io.github.hamidbahreini.remember.uitest), so a test never
# touches the Dev app I may be studying in at the same time.
need_app_in_front() {
  local current waited=0 wanted="${UI_PACKAGE:-io.github.hamidbahreini.remember}"
  while :; do
    current="$(focus)"
    [[ "$current" == *"$wanted"* ]] && return 0
    [[ "${UI_ALLOW_PICKER:-}" == 1 && "$current" == *documentsui* ]] && return 0
    # A drop-down menu is a window of its own, without the app's name: it counts when the app owns it.
    [[ "$current" != *"$wanted"* && "$(focus_package)" == "$wanted"* ]] && return 0
    [[ "$waited" -ge "${UI_WAIT_FRONT:-0}" ]] && break
    sleep 3; waited=$((waited + 3))
  done
  # The name of another app is not printed: what I have open is none of the script's business.
  [[ "$current" == *io.github.hamidbahreini.remember* ]] || current="another app or the system"
  die "$wanted is not in front (focus: ${current:-unknown}); not looking, not touching"
}

# "net off" writes what it changed into a script on the phone; the timer, "net back" and "session end" run it.
net_restore=/data/local/tmp/remember-net-restore.sh
net_pid=/data/local/tmp/remember-net-guard.pid
net_pending() { [[ "$(sh "test -f $net_restore && echo yes")" == yes ]]; }
# Stopping a timer: the phone's shell takes `kill` only when its `sleep` ends, and then exits without running the
# rest (checked on the phone), so a stopped timer never puts anything back. Never kill its `sleep` instead: the shell
# would go on at once.
net_back() { sh "kill \$(cat $net_pid 2>/dev/null) 2>/dev/null; sh $net_restore" >/dev/null; }
net_now() {
  local airplane wifi apm bluetooth
  airplane="$(sh settings get global airplane_mode_on | sed 's/^1$/on/; s/^0$/off/')"
  wifi="$(sh cmd wifi status | head -n1 | sed 's/^Wifi is //')"
  apm="$(sh settings get secure wifi_apm_state | sed 's/^1$/stays on/; s/^0$/turns off/; s/^null$/not set/')"
  bluetooth="$(sh settings get global bluetooth_on | sed 's/^0$/off/; s/^[12]$/on/')"
  echo "airplane mode $airplane, Wi-Fi $wifi, Wi-Fi in airplane mode: $apm, Bluetooth $bluetooth"
}

command="$1"; shift
case "$command" in
  shot|dump|has|wait|tap|tapxy|hold|type|clear|key|swipe) need_app_in_front ;;
esac
case "$command" in
  focus) focus ;;
  state)
    awake="$(sh dumpsys power | grep -c 'mWakefulness=Awake' || true)"
    locked="$(sh dumpsys window | grep -c 'isKeyguardShowing=true' || true)"
    if [[ "$awake" -ge 1 && "$locked" -eq 0 ]]; then echo "screen on, unlocked"; else echo "screen off or locked"; exit 1; fi ;;
  shot)
    [[ $# -ge 1 ]] || die "shot needs a file name"
    mkdir -p "$(dirname "$1")"
    adb exec-out screencap -p > "$1"
    [[ "$(head -c 8 "$1" | od -An -tx1 | tr -d ' \n')" == "89504e470d0a1a0a" ]] || die "screenshot failed: $1"
    echo "$1" ;;
  dump) dump ;;
  has) [[ -n "$(find "$1")" ]] ;;
  wait)
    for _ in $(seq 1 "${2:-10}"); do
      [[ -n "$(find "$1")" ]] && exit 0
      sleep 1
    done
    die "'$1' did not appear on screen" ;;
  tap)
    point="$(find "$1" "${2:-1}")"
    [[ -n "$point" ]] || die "nothing on screen shows '$1'"
    # shellcheck disable=SC2086
    sh input tap $point ;;
  tapxy) sh input tap "$1" "$2" ;;
  hold)
    point="$(find "$1" "${2:-1}")"
    [[ -n "$point" ]] || die "nothing on screen shows '$1'"
    # A swipe that doesn't move is a long press.
    # shellcheck disable=SC2086
    sh input swipe $point $point 800 ;;
  type)
    # `input text` needs spaces written as %s; other shell characters are quoted for the device shell.
    text="${1// /%s}"
    adb shell input text "'${text//\'/\'\\\'\'}'" ;;
  clear)
    sh input keyevent KEYCODE_MOVE_END
    keys=""; for _ in $(seq 1 "${1:-40}"); do keys+=" KEYCODE_DEL"; done
    # shellcheck disable=SC2086
    sh input keyevent $keys ;;
  key)
    case "$1" in
      back) sh input keyevent KEYCODE_BACK ;;
      home) sh input keyevent KEYCODE_HOME ;;
      enter) sh input keyevent KEYCODE_ENTER ;;
      *) sh input keyevent "$1" ;;
    esac ;;
  swipe)
    size="$(sh wm size | awk -F': ' '/Physical/ {print $2}')"; w="${size%x*}"; h="${size#*x}"
    y="${2:-$((h / 2))}"
    case "$1" in
      up) sh input swipe $((w / 2)) $((h * 7 / 10)) $((w / 2)) $((h * 3 / 10)) 300 ;;
      down) sh input swipe $((w / 2)) $((h * 3 / 10)) $((w / 2)) $((h * 7 / 10)) 300 ;;
      left) sh input swipe $((w * 8 / 10)) "$y" $((w * 2 / 10)) "$y" 300 ;;
      right) sh input swipe $((w * 2 / 10)) "$y" $((w * 8 / 10)) "$y" 300 ;;
      *) die "swipe needs up, down, left or right" ;;
    esac ;;
  night)
    case "$1" in
      get) sh cmd uimode night | sed 's/Night mode: //' ;;
      yes|no|auto) sh cmd uimode night "$1" >/dev/null ;;
      *) die "night needs get, yes, no or auto" ;;
    esac ;;
  lang)
    [[ "$1" == io.github.hamidbahreini.remember* ]] || die "lang is only for the Remember apps"
    sh cmd locale set-app-locales "$1" --locales "$2" >/dev/null ;;
  start)
    pkg="$1"; shift
    sh am force-stop "$pkg"
    if [[ $# -ge 1 ]]; then
      activity="$1"; shift
      sh am start -W -n "$pkg/$activity" "$@" >/dev/null
    else
      sh am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$pkg/io.github.hamidbahreini.remember.MainActivity" >/dev/null
    fi ;;
  packages)
    for pkg in io.github.hamidbahreini.remember io.github.hamidbahreini.remember.dev io.github.hamidbahreini.remember.uitest com.yaad.app com.yaad.app.dev com.yaad.app.uitest; do
      info="$(sh dumpsys package "$pkg" || true)"
      version="$(awk -F= '/versionName=/ && !seen++ {print $2}' <<<"$info")"
      updated="$(awk -F= '/lastUpdateTime=/ && !seen++ {print $2}' <<<"$info")"
      echo "$pkg: ${version:-not installed}${updated:+ (updated $updated)}"
    done ;;
  jobs)
    [[ "${1:-}" == io.github.hamidbahreini.remember* ]] || die "jobs is only for the Remember apps"
    app_id="$(sh dumpsys package "$1" | awk -F= '/^ *appId=/ && !seen++ {print $2}')"
    [[ "$app_id" =~ ^[0-9]+$ ]] || die "$1 is not installed"
    # Android's report on one package still lists other apps; only the blocks of this app's own jobs are printed.
    sh dumpsys jobscheduler "$1" | awk -v me=":u0a$((app_id - 10000))/" '
      /^[^ ]/ || /^  [^ ]/ { p = 0 }
      /^  JOB / && index($0, me) {
        p = 1; id = substr($0, index($0, me) + length(me)); sub(/:.*/, "", id)
        name = $0; sub(/^[^#]*#/, "", name); sub(/#.*/, "", name)
        print "job " id ": " name; next
      }
      p && /(Satisfied|Unsatisfied) constraints|Ready:|Backoff:/ { sub(/^ +/, "  "); print }' ;;
  session)
    state_file="${XDG_STATE_HOME:-$HOME/.local/state}/remember/ui-session-$serial"
    zen_names=(off priority on alarms) # Settings.Global.zen_mode 0..3 → `cmd notification set_dnd`
    guard_pid=/data/local/tmp/remember-session-guard.pid # the timer that ends a forgotten session
    case "${1:-}" in
      start)
        # Only when I'm not using the phone: the home screen or the UI test app must be in front.
        front="$(focus)"
        if [[ "$front" != *io.github.hamidbahreini.remember.uitest* && "$front" != *[Ll]auncher* ]]; then
          [[ "$front" == *io.github.hamidbahreini.remember* ]] || front="another app or the system"
          die "the phone looks in use ($front in front); not starting. Ask me first."
        fi
        mkdir -p "$(dirname "$state_file")"
        if [[ ! -f "$state_file" ]]; then # a second "start" keeps the first saved state
          zen="$(sh settings get global zen_mode)"
          volume="$(sh cmd media_session volume --stream 3 --get | sed -n 's/.*volume is \([0-9]*\).*/\1/p')"
          night="$(sh cmd uimode night | sed 's/Night mode: //')"
          printf 'zen=%s\nvolume=%s\nnight=%s\n' "${zen:-0}" "$volume" "$night" > "$state_file"
        fi
        sh cmd notification set_dnd on >/dev/null
        # A timer on the phone puts everything back if the session is never ended (a lost cable, a crash).
        zen="$(sed -n 's/^zen=//p' "$state_file")"; volume="$(sed -n 's/^volume=//p' "$state_file")"; night="$(sed -n 's/^night=//p' "$state_file")"
        restore="cmd notification set_dnd ${zen_names[${zen:-0}]:-off}"
        [[ -n "$volume" ]] && restore="$restore; cmd media_session volume --stream 3 --set $volume"
        [[ "$night" =~ ^(yes|no|auto)$ ]] && restore="$restore; cmd uimode night $night"
        minutes="${UI_SESSION_MINUTES:-60}"
        [[ "$minutes" =~ ^[0-9]+$ ]] || die "UI_SESSION_MINUTES must be a number of minutes"
        sh "kill \$(cat $guard_pid 2>/dev/null) 2>/dev/null; nohup sh -c 'sleep $((minutes * 60)); $restore; rm -f $guard_pid' >/dev/null 2>&1 & echo \$! > $guard_pid"
        echo "session started: Do Not Disturb on for at most $minutes minutes (saved: $(tr '\n' ' ' < "$state_file"))" ;;
      end)
        [[ -f "$state_file" ]] || die "no session was started on $serial"
        zen="$(sed -n 's/^zen=//p' "$state_file")"; volume="$(sed -n 's/^volume=//p' "$state_file")"; night="$(sed -n 's/^night=//p' "$state_file")"
        sh cmd notification set_dnd "${zen_names[${zen:-0}]:-off}" >/dev/null
        [[ -n "$volume" ]] && sh cmd media_session volume --stream 3 --set "$volume" >/dev/null
        [[ "$night" =~ ^(yes|no|auto)$ ]] && sh cmd uimode night "$night" >/dev/null
        sh "kill \$(cat $guard_pid 2>/dev/null) 2>/dev/null; rm -f $guard_pid" || true
        net_pending && net_back
        rm -f "$state_file"
        echo "session ended: Do Not Disturb $(sh settings get global zen_mode | sed 's/^0$/off/'), media volume $volume, dark theme $night; $(net_now)" ;;
      *) die "session needs start or end" ;;
    esac ;;
  net)
    # My phone is my main phone: a test that takes it offline always starts with a timer on the phone that puts the
    # network back by itself after a few minutes, like the session's timer, so a lost cable or a crash never
    # leaves it offline.
    case "${1:-}" in
      get) net_now ;;
      off)
        what="${2:-}"; minutes="${3:-3}"
        [[ "$what" =~ ^(wifi|airplane|all)$ ]] || die "net off needs wifi, airplane or all"
        [[ "$minutes" =~ ^[0-9]+$ ]] && (( minutes >= 1 && minutes <= 10 )) || die "the network comes back after 1 to 10 minutes"
        # What to put back is saved before the first change; a second "net off" keeps it.
        if ! net_pending; then
          airplane="$(sh settings get global airplane_mode_on)"
          wifi="$(sh cmd wifi status | head -n1)"
          apm="$(sh settings get secure wifi_apm_state)"
          [[ "$airplane" =~ ^[01]$ && "$wifi" =~ ^Wifi\ is\ (enabled|disabled)$ ]] || die "could not read airplane mode and Wi-Fi; nothing changed"
          # Airplane mode first, then Wi-Fi, then Android's memory of "Wi-Fi in airplane mode" (turning Wi-Fi on or
          # off during airplane mode changes it). Airplane mode off brings Bluetooth back by itself.
          lines=("cmd connectivity airplane-mode $([[ "$airplane" == 1 ]] && echo enable || echo disable)" "sleep 2"
                 "cmd wifi set-wifi-enabled $([[ "$wifi" == *enabled ]] && echo enabled || echo disabled)" "sleep 2")
          if [[ "$apm" =~ ^[01]$ ]]; then lines+=("settings put secure wifi_apm_state $apm"); else lines+=("settings delete secure wifi_apm_state"); fi
          lines+=("rm -f $net_restore $net_pid")
          sh "printf '%s\n' $(printf "'%s' " "${lines[@]}") > $net_restore"
        fi
        sh "kill \$(cat $net_pid 2>/dev/null) 2>/dev/null; nohup sh -c 'sleep $((minutes * 60)); sh $net_restore' >/dev/null 2>&1 & echo \$! > $net_pid"
        [[ "$(sh "test -f $net_restore && kill -0 \$(cat $net_pid) && echo running")" == running ]] ||
          die "the timer that brings the network back is not running; not going offline"
        case "$what" in
          wifi) sh cmd wifi set-wifi-enabled disabled >/dev/null ;;
          airplane) sh cmd connectivity airplane-mode enable >/dev/null ;;
          # Wi-Fi off before airplane mode, so Android's memory of "Wi-Fi in airplane mode" stays as it is.
          all) sh "cmd wifi set-wifi-enabled disabled; cmd connectivity airplane-mode enable" >/dev/null ;;
        esac
        echo "offline ($what) for at most $minutes minutes, then the phone puts the network back by itself; 'net back' does it now" ;;
      back)
        if net_pending; then net_back; echo "network put back: $(net_now)"; else echo "nothing to put back: $(net_now)"; fi ;;
      *) die "net needs get, off or back" ;;
    esac ;;
  *) die "unknown command: $command" ;;
esac
